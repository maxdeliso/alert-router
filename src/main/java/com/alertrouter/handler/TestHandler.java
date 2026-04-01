package com.alertrouter.handler;

import com.alertrouter.engine.RoutingEngine;
import com.alertrouter.engine.StateStore;
import com.alertrouter.model.Alert;
import io.javalin.http.Context;

public class TestHandler {

    private final StateStore stateStore;
    private final RoutingEngine engine;

    public TestHandler(StateStore stateStore, RoutingEngine engine) {
        this.stateStore = stateStore;
        this.engine = engine;
    }

    public void dryRun(Context ctx) {
        Alert alert = ctx.bodyAsClass(Alert.class);

        String validationError = AlertsHandler.validate(alert);
        if (validationError != null) { ctx.status(400).json(error(validationError)); return; }

        ctx.status(200).json(engine.evaluate(alert, stateStore.get()));
    }

    private record ErrorResponse(String error) {}

    private static ErrorResponse error(String message) {
        return new ErrorResponse(message);
    }
}
