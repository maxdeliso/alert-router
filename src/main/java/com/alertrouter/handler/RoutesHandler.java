package com.alertrouter.handler;

import com.alertrouter.model.RoutingConfig;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.javalin.http.Context;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

public class RoutesHandler {

    private final ConcurrentMap<String, RoutingConfig> store = new ConcurrentHashMap<>();

    public void upsert(Context ctx) {
        RoutingConfig config = ctx.bodyAsClass(RoutingConfig.class);

        if (config.id() == null)         { ctx.status(400).json(error("id is required"));         return; }
        if (config.conditions() == null) { ctx.status(400).json(error("conditions is required")); return; }
        if (config.target() == null)     { ctx.status(400).json(error("target is required"));     return; }
        if (config.priority() == null)   { ctx.status(400).json(error("priority is required"));   return; }

        boolean created = store.putIfAbsent(config.id(), config) == null;
        if (!created) store.put(config.id(), config);

        ctx.status(created ? 201 : 200).json(new UpsertResponse(config.id(), created));
    }

    private static record UpsertResponse(String id, boolean created) {}

    private static record ErrorResponse(String error) {}

    private static ErrorResponse error(String message) {
        return new ErrorResponse(message);
    }
}
