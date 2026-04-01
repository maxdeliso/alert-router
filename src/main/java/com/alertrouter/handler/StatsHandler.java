package com.alertrouter.handler;

import com.alertrouter.engine.StateStore;
import io.javalin.http.Context;

public class StatsHandler {

    private final StateStore stateStore;

    public StatsHandler(StateStore stateStore) {
        this.stateStore = stateStore;
    }

    public void get(Context ctx) {
        ctx.json(stateStore.get().stats());
    }
}
