package com.alertrouter.handler;

import com.alertrouter.engine.StateStore;
import com.alertrouter.model.RoutingConfig;
import com.alertrouter.model.Target;
import io.javalin.http.Context;

import java.time.DateTimeException;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;

public class RoutesHandler {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final StateStore stateStore;

    public RoutesHandler(StateStore stateStore) {
        this.stateStore = stateStore;
    }

    public void list(Context ctx) {
        ctx.json(new ListResponse(List.copyOf(stateStore.get().routes().values())));
    }

    public void upsert(Context ctx) {
        RoutingConfig config = ctx.bodyAsClass(RoutingConfig.class);

        if (config.id() == null)         { ctx.status(400).json(error("id is required"));         return; }
        if (config.conditions() == null) { ctx.status(400).json(error("conditions is required")); return; }
        if (config.target() == null)     { ctx.status(400).json(error("target is required"));     return; }
        if (config.priority() == null)   { ctx.status(400).json(error("priority is required"));   return; }

        String targetError = validateTarget(config.target());
        if (targetError != null) { ctx.status(400).json(error(targetError)); return; }

        if (config.suppressionWindowSeconds() < 0) {
            ctx.status(400).json(error("suppression_window_seconds must not be negative"));
            return;
        }

        if (config.activeHours() != null) {
            String hoursError = validateActiveHours(config.activeHours());
            if (hoursError != null) { ctx.status(400).json(error(hoursError)); return; }
        }

        boolean created = stateStore.upsertRoute(config);
        ctx.status(created ? 201 : 200).json(new UpsertResponse(config.id(), created));
    }

    public void delete(Context ctx) {
        String id = ctx.pathParam("id");
        if (!stateStore.removeRoute(id)) {
            ctx.status(404).json(error("route not found"));
            return;
        }
        ctx.json(new DeleteResponse(id, true));
    }

    private static String validateTarget(Target target) {
        return switch (target) {
            case Target.Slack s     -> s.channel()    == null ? "target.channel is required for slack targets"         : null;
            case Target.Email e     -> e.address()    == null ? "target.address is required for email targets"         : null;
            case Target.PagerDuty p -> p.serviceKey() == null ? "target.service_key is required for pagerduty targets" : null;
            case Target.Webhook w   -> w.url()        == null ? "target.url is required for webhook targets"           : null;
        };
    }

    private static String validateActiveHours(RoutingConfig.ActiveHours activeHours) {
        if (activeHours.timezone() == null) return "active_hours.timezone is required";
        if (activeHours.start()    == null) return "active_hours.start is required";
        if (activeHours.end()      == null) return "active_hours.end is required";
        try { ZoneId.of(activeHours.timezone()); }
        catch (DateTimeException e) { return "active_hours.timezone is not a valid IANA timezone"; }
        try { LocalTime.parse(activeHours.start(), HH_MM); }
        catch (DateTimeParseException e) { return "active_hours.start must be in HH:mm format"; }
        try { LocalTime.parse(activeHours.end(), HH_MM); }
        catch (DateTimeParseException e) { return "active_hours.end must be in HH:mm format"; }
        return null;
    }

    private record ListResponse(List<RoutingConfig> routes) {}

    private record DeleteResponse(String id, boolean deleted) {}

    private record UpsertResponse(String id, boolean created) {}

    private record ErrorResponse(String error) {}

    private static ErrorResponse error(String message) {
        return new ErrorResponse(message);
    }
}
