package com.alertrouter.handler;

import com.alertrouter.model.Alert;
import com.alertrouter.model.RoutingResult;
import com.alertrouter.stats.StatsStore;
import io.javalin.http.Context;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.stream.Stream;

public class AlertsHandler {

    private record Entry(Alert alert, RoutingResult result) {}

    private final ConcurrentMap<String, Entry> store = new ConcurrentHashMap<>();
    private final StatsStore statsStore;

    public AlertsHandler(StatsStore statsStore) {
        this.statsStore = statsStore;
    }

    public void clear() {
        store.clear();
    }

    public void submit(Context ctx) {
        Alert alert = ctx.bodyAsClass(Alert.class);

        if (alert.id() == null)        { ctx.status(400).json(error("id is required"));        return; }
        if (alert.severity() == null)  { ctx.status(400).json(error("severity is required"));  return; }
        if (alert.service() == null)   { ctx.status(400).json(error("service is required"));   return; }
        if (alert.group() == null)     { ctx.status(400).json(error("group is required"));     return; }
        if (alert.timestamp() == null) { ctx.status(400).json(error("timestamp is required")); return; }

        try { OffsetDateTime.parse(alert.timestamp()); }
        catch (DateTimeParseException e) {
            ctx.status(400).json(error("timestamp must be a valid ISO 8601 date-time with offset"));
            return;
        }

        RoutingResult result = unrouted(alert.id());
        store.put(alert.id(), new Entry(alert, result));
        statsStore.record(alert, result);
        ctx.status(200).json(result);
    }

    public void fetch(Context ctx) {
        String id = ctx.pathParam("id");
        Entry entry = store.get(id);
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

        Stream<Entry> stream = store.values().stream();

        if (service != null)
            stream = stream.filter(e -> service.equals(e.alert().service()));
        if (severity != null)
            stream = stream.filter(e -> severity.equals(e.alert().severity().getValue()));
        if (routed != null)
            stream = stream.filter(e -> Boolean.parseBoolean(routed) == (e.result().routedTo() != null));
        if (suppressed != null)
            stream = stream.filter(e -> Boolean.parseBoolean(suppressed) == e.result().suppressed());

        List<RoutingResult> results = stream.map(Entry::result).toList();
        ctx.json(new ListResponse(results, results.size()));
    }

    private record ListResponse(List<RoutingResult> alerts, int total) {}

    private static RoutingResult unrouted(String alertId) {
        return new RoutingResult(
                alertId,
                null,
                false,
                null,
                List.of(),
                new RoutingResult.EvaluationDetails(0, 0, 0, false)
        );
    }

    private static record ErrorResponse(String error) {}

    private static ErrorResponse error(String message) {
        return new ErrorResponse(message);
    }
}
