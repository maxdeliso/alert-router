package com.alertrouter.engine;

import com.alertrouter.model.RoutingConfig;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Single source of truth for all routing state. Mutations are applied as CAS
 * swaps on an AtomicReference<AppState>, so readers always observe a consistent
 * immutable snapshot with no locking required.
 */
public class StateStore {

    private final AtomicReference<AppState> ref = new AtomicReference<>(AppState.empty());

    /** Returns the current consistent snapshot. */
    public AppState get() {
        return ref.get();
    }

    /**
     * Attempts to atomically replace {@code expected} with {@code update}.
     * Returns {@code true} if the swap succeeded, {@code false} if the reference
     * has since changed (caller should re-read and retry).
     */
    public boolean compareAndSet(AppState expected, AppState update) {
        return ref.compareAndSet(expected, update);
    }

    /**
     * Inserts or replaces a route.
     *
     * @return {@code true} if the route was newly created, {@code false} if it replaced an existing one
     */
    public boolean upsertRoute(RoutingConfig config) {
        AppState current, next;
        boolean created;
        do {
            current = ref.get();
            created = !current.routes().containsKey(config.id());
            next = current.withRoute(config);
        } while (!ref.compareAndSet(current, next));
        return created;
    }

    /**
     * Removes a route by ID.
     *
     * @return {@code true} if the route existed and was removed, {@code false} if it was not found
     */
    public boolean removeRoute(String id) {
        AppState current, next;
        do {
            current = ref.get();
            if (!current.routes().containsKey(id)) return false;
            next = current.withoutRoute(id);
        } while (!ref.compareAndSet(current, next));
        return true;
    }

    /** Atomically replaces all state with an empty snapshot. */
    public void reset() {
        ref.set(AppState.empty());
    }
}
