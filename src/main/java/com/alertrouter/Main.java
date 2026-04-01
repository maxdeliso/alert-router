package com.alertrouter;

import com.alertrouter.handler.AlertsHandler;
import com.alertrouter.handler.ResetHandler;
import com.alertrouter.handler.RoutesHandler;
import com.alertrouter.handler.StatsHandler;
import com.alertrouter.handler.TestHandler;
import com.alertrouter.stats.StatsStore;
import com.fasterxml.jackson.core.JacksonException;
import io.javalin.Javalin;
import io.javalin.http.Context;

public class Main {

    public static void main(String[] args) {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        createApp().start(port);
    }

    public static Javalin createApp() {
        StatsStore statsStore = new StatsStore();
        RoutesHandler routesHandler = new RoutesHandler();
        AlertsHandler alertsHandler = new AlertsHandler(statsStore);
        StatsHandler statsHandler = new StatsHandler(statsStore);
        TestHandler testHandler = new TestHandler();
        ResetHandler resetHandler = new ResetHandler(routesHandler, alertsHandler, statsStore);

        return Javalin.create(config -> {
            config.routes.exception(JacksonException.class, (e, ctx) ->
                    ctx.status(400).json("{\"error\":\"" + e.getOriginalMessage() + "\"}"));

            config.routes.get("/health", Main::health);
            config.routes.post("/reset", resetHandler::reset);
            config.routes.get("/routes", routesHandler::list);
            config.routes.post("/routes", routesHandler::upsert);
            config.routes.delete("/routes/{id}", routesHandler::delete);
            config.routes.get("/stats", statsHandler::get);
            config.routes.post("/test", testHandler::dryRun);
            config.routes.get("/alerts", alertsHandler::list);
            config.routes.post("/alerts", alertsHandler::submit);
            config.routes.get("/alerts/{id}", alertsHandler::fetch);
        });
    }

    private static void health(Context ctx) {
        ctx.json("{\"status\":\"ok\"}");
    }
}
