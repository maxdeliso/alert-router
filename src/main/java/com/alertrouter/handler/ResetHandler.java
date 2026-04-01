package com.alertrouter.handler;

import com.alertrouter.engine.StateStore;
import io.javalin.http.Context;

public class ResetHandler {

    private final StateStore stateStore;

    public ResetHandler(StateStore stateStore) {
        this.stateStore = stateStore;
    }

    public void reset(Context ctx) {
        stateStore.reset();
        ctx.json("{\"status\":\"ok\"}");
    }
}
