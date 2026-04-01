package com.alertrouter.handler;

import com.alertrouter.engine.AppState;
import com.alertrouter.engine.RoutingEngine;
import com.alertrouter.engine.StateStore;
import com.alertrouter.model.Alert;
import com.alertrouter.model.RoutingResult;
import io.javalin.http.Context;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.stream.Stream;

public class AlertsHandler {

    private final StateStore stateStore;
    private final RoutingEngine engine;

    public AlertsHandler(StateStore stateStore, RoutingEngine engine) {
        this.stateStore = stateStore;
        this.engine = engine;
    }

    public void submit(Context ctx) {
        Alert alert = ctx.bodyAsClass(Alert.class);

        String validationError = validate(alert);
        if (validationError != null) { ctx.status(400).json(error(validationError)); return; }

        // CAS loop: evaluate, record alert, update stats, and advance suppression window atomically
        AppState current, next;
        RoutingResult result;
        do {
            current = stateStore.get();
            result = engine.evaluate(alert, current);
            next = current.withAlert(alert, result);
            if (!result.suppressed() && result.routedTo() != null) {
                Instant alertInstant = OffsetDateTime.parse(alert.timestamp()).toInstant();
                next = next.withSuppressionWindow(
                        result.routedTo().routeId(), alert.service(), alertInstant);
            }
        } while (!stateStore.compareAndSet(current, next));

        ctx.status(200).json(result);
    }

    public void fetch(Context ctx) {
        String id = ctx.pathParam("id");
        AppState.AlertEntry entry = stateStore.get().alerts().get(id);
        if (entry == null) {
            ctx.status(404).json(error("alert not found"));
            return;
        }
        ctx.json(entry.result());
    }

    public void list(Context ctx) {
        String service    = ctx.queryParam("service");
        String severity   = ctx.queryParam("severity");
        String routed     = ctx.queryParam("routed");
        String suppressed = ctx.queryParam("suppressed");

        Stream<AppState.AlertEntry> stream = stateStore.get().alerts().values().stream();

        if (service != null)
            stream = stream.filter(e -> service.equals(e.alert().service()));
        if (severity != null)
            stream = stream.filter(e -> severity.equals(e.alert().severity().getValue()));
        if (routed != null)
            stream = stream.filter(e -> Boolean.parseBoolean(routed) == (e.result().routedTo() != null));
        if (suppressed != null)
            stream = stream.filter(e -> Boolean.parseBoolean(suppressed) == e.result().suppressed());

        List<RoutingResult> results = stream.map(AppState.AlertEntry::result).toList();
        ctx.json(new ListResponse(results, results.size()));
    }

    static String validate(Alert alert) {
        if (alert.id() == null)        return "id is required";
        if (alert.severity() == null)  return "severity is required";
        if (alert.service() == null)   return "service is required";
        if (alert.group() == null)     return "group is required";
        if (alert.timestamp() == null) return "timestamp is required";
        try { OffsetDateTime.parse(alert.timestamp()); }
        catch (DateTimeParseException e) { return "timestamp must be a valid ISO 8601 date-time with offset"; }
        return null;
    }

    private record ListResponse(List<RoutingResult> alerts, int total) {}

    private record ErrorResponse(String error) {}

    private static ErrorResponse error(String message) {
        return new ErrorResponse(message);
    }
}
