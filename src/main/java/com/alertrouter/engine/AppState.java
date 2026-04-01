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

    /**
     * Produces the next state for a single alert publication:
     * <ol>
     *   <li>stores the alert + result</li>
     *   <li>updates stats</li>
     *   <li>advances the suppression window (only when routed and not suppressed)</li>
     * </ol>
     * All four components are assembled into one new AppState so the CAS swap
     * in StateStore publishes them as a single atomic transition.
     */
    public AppState publishAlert(Alert alert, RoutingResult result, Instant alertInstant) {
        var nextAlerts = new HashMap<>(alerts);
        nextAlerts.put(alert.id(), new AlertEntry(alert, result));

        Map<String, Instant> nextWindows = suppressionWindows;
        if (!result.suppressed() && result.routedTo() != null) {
            var w = new HashMap<>(suppressionWindows);
            w.put(suppressionKey(result.routedTo().routeId(), alert.service()), alertInstant);
            nextWindows = Map.copyOf(w);
        }

        return new AppState(routes, Map.copyOf(nextAlerts), nextWindows, stats.record(alert, result));
    }

    /** Low-level helper: stores a result without touching stats or suppression windows. */
    public AppState withAlert(Alert alert, RoutingResult result) {
        var next = new HashMap<>(alerts);
        next.put(alert.id(), new AlertEntry(alert, result));
        return new AppState(routes, Map.copyOf(next), suppressionWindows, stats);
    }

    /** Low-level helper: advances one suppression window without touching other fields. */
    public AppState withSuppressionWindow(String routeId, String service, Instant timestamp) {
        var next = new HashMap<>(suppressionWindows);
        next.put(suppressionKey(routeId, service), timestamp);
        return new AppState(routes, alerts, Map.copyOf(next), stats);
    }

    public static String suppressionKey(String routeId, String service) {
        return routeId + "|" + service;
    }
}
