package com.alertrouter;

import com.alertrouter.handler.RoutesHandler;
import io.javalin.Javalin;
import io.javalin.http.Context;

public class Main {

    public static void main(String[] args) {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        createApp().start(port);
    }

    public static Javalin createApp() {
        RoutesHandler routesHandler = new RoutesHandler();

        return Javalin.create(config -> {
            config.routes.get("/health", Main::health);
            config.routes.post("/routes", routesHandler::upsert);
        });
    }

    private static void health(Context ctx) {
        ctx.json("{\"status\":\"ok\"}");
    }
}
