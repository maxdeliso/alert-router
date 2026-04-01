package com.alertrouter.engine;

import com.alertrouter.model.Alert;
import com.alertrouter.model.RoutingConfig;
import com.alertrouter.model.RoutingResult;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Immutable snapshot of all routing state. Every mutation returns a new instance;
 * the StateStore publishes updates atomically via CAS on an AtomicReference.
 */
public record AppState(
        Map<String, RoutingConfig> routes,
        Map<String, AlertEntry> alerts,
        Map<String, Instant> suppressionWindows,
        Stats stats
) {
    public record AlertEntry(Alert alert, RoutingResult result) {}

    public static AppState empty() {
        return new AppState(Map.of(), Map.of(), Map.of(), Stats.empty());
    }

    public AppState withRoute(RoutingConfig config) {
        var next = new HashMap<>(routes);
        next.put(config.id(), config);
        return new AppState(Map.copyOf(next), alerts, suppressionWindows, stats);
    }

    public AppState withoutRoute(String id) {
        var next = new HashMap<>(routes);
        next.remove(id);
        return new AppState(Map.copyOf(next), alerts, suppressionWindows, stats);
    }

    /** Records the alert result and updates stats atomically in the same write. */
    public AppState withAlert(Alert alert, RoutingResult result) {
        var next = new HashMap<>(alerts);
        next.put(alert.id(), new AlertEntry(alert, result));
        return new AppState(routes, Map.copyOf(next), suppressionWindows, stats.record(alert, result));
    }

    /** Records a new suppression reference timestamp for the given route+service pair. */
    public AppState withSuppressionWindow(String routeId, String service, Instant timestamp) {
        var next = new HashMap<>(suppressionWindows);
        next.put(suppressionKey(routeId, service), timestamp);
        return new AppState(routes, alerts, Map.copyOf(next), stats);
    }

    public static String suppressionKey(String routeId, String service) {
        return routeId + "|" + service;
    }
}
