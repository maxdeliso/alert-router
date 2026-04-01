package com.alertrouter;

import com.alertrouter.engine.RoutingEngine;
import com.alertrouter.engine.StateStore;
import com.alertrouter.handler.AlertsHandler;
import com.alertrouter.handler.ResetHandler;
import com.alertrouter.handler.RoutesHandler;
import com.alertrouter.handler.StatsHandler;
import com.alertrouter.handler.TestHandler;
import com.fasterxml.jackson.core.JacksonException;
import io.javalin.Javalin;
import io.javalin.http.Context;

public class Main {

    public static void main(String[] args) {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        createApp().start(port);
    }

    public static Javalin createApp() {
        StateStore stateStore = new StateStore();
        RoutingEngine engine  = new RoutingEngine();

        RoutesHandler routesHandler = new RoutesHandler(stateStore);
        AlertsHandler alertsHandler = new AlertsHandler(stateStore, engine);
        StatsHandler  statsHandler  = new StatsHandler(stateStore);
        TestHandler   testHandler   = new TestHandler(stateStore, engine);
        ResetHandler  resetHandler  = new ResetHandler(stateStore);

        return Javalin.create(config -> {
            config.routes.exception(JacksonException.class, (e, ctx) ->
                    ctx.status(400).json("{\"error\":\"" + e.getOriginalMessage() + "\"}"));

            config.routes.get("/health",         Main::health);
            config.routes.post("/reset",         resetHandler::reset);
            config.routes.get("/stats",          statsHandler::get);
            config.routes.get("/routes",         routesHandler::list);
            config.routes.post("/routes",        routesHandler::upsert);
            config.routes.delete("/routes/{id}", routesHandler::delete);
            config.routes.get("/alerts",         alertsHandler::list);
            config.routes.post("/alerts",        alertsHandler::submit);
            config.routes.get("/alerts/{id}",    alertsHandler::fetch);
            config.routes.post("/test",          testHandler::dryRun);
        });
    }

    private static void health(Context ctx) {
        ctx.json("{\"status\":\"ok\"}");
    }
}
