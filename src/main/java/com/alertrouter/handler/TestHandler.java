package com.alertrouter.handler;

import com.alertrouter.model.Alert;
import com.alertrouter.model.RoutingResult;
import io.javalin.http.Context;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;

public class TestHandler {

    public void dryRun(Context ctx) {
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

        ctx.status(200).json(unrouted(alert.id()));
    }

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
