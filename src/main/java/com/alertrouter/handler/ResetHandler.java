package com.alertrouter.handler;

import com.alertrouter.stats.StatsStore;
import io.javalin.http.Context;

public class ResetHandler {

    private final RoutesHandler routesHandler;
    private final AlertsHandler alertsHandler;
    private final StatsStore statsStore;

    public ResetHandler(RoutesHandler routesHandler, AlertsHandler alertsHandler, StatsStore statsStore) {
        this.routesHandler = routesHandler;
        this.alertsHandler = alertsHandler;
        this.statsStore = statsStore;
    }

    public void reset(Context ctx) {
        routesHandler.clear();
        alertsHandler.clear();
        statsStore.clear();
        ctx.json("{\"status\":\"ok\"}");
    }
}
