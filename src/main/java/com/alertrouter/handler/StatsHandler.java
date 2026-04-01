package com.alertrouter.handler;

import com.alertrouter.stats.StatsStore;
import io.javalin.http.Context;

public class StatsHandler {

    private final StatsStore statsStore;

    public StatsHandler(StatsStore statsStore) {
        this.statsStore = statsStore;
    }

    public void get(Context ctx) {
        ctx.json(statsStore.snapshot());
    }
}
