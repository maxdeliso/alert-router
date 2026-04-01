package com.alertrouter.engine;

import com.alertrouter.model.Alert;
import com.alertrouter.model.RoutingResult;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.HashMap;
import java.util.Map;

/**
 * Immutable stats snapshot. Updated alongside alert results inside the same CAS write,
 * so totals and alert store are always consistent.
 */
public record Stats(
        @JsonProperty("total_alerts_processed") long totalAlertsProcessed,
        @JsonProperty("total_routed")            long totalRouted,
        @JsonProperty("total_suppressed")        long totalSuppressed,
        @JsonProperty("total_unrouted")          long totalUnrouted,
        @JsonProperty("by_severity")             Map<String, Long> bySeverity,
        @JsonProperty("by_route")                Map<String, RouteStats> byRoute,
        @JsonProperty("by_service")              Map<String, Long> byService
) {
    public record RouteStats(
            @JsonProperty("total_matched")    long totalMatched,
            @JsonProperty("total_routed")     long totalRouted,
            @JsonProperty("total_suppressed") long totalSuppressed
    ) {}

    public static Stats empty() {
        return new Stats(0, 0, 0, 0, Map.of(), Map.of(), Map.of());
    }

    public Stats record(Alert alert, RoutingResult result) {
        boolean routed     = !result.suppressed() && result.routedTo() != null;
        boolean suppressed = result.suppressed();
        boolean unrouted   = !result.suppressed() && result.routedTo() == null;

        var nextBySeverity = increment(bySeverity, alert.severity().getValue());
        var nextByService  = increment(byService,  alert.service());

        var nextByRoute = new HashMap<>(byRoute);
        for (String routeId : result.matchedRoutes()) {
            boolean isWinner = result.routedTo() != null && routeId.equals(result.routedTo().routeId());
            RouteStats prev = nextByRoute.getOrDefault(routeId, new RouteStats(0, 0, 0));
            nextByRoute.put(routeId, new RouteStats(
                    prev.totalMatched()    + 1,
                    prev.totalRouted()     + (isWinner && routed     ? 1 : 0),
                    prev.totalSuppressed() + (isWinner && suppressed ? 1 : 0)
            ));
        }

        return new Stats(
                totalAlertsProcessed + 1,
                totalRouted     + (routed     ? 1 : 0),
                totalSuppressed + (suppressed ? 1 : 0),
                totalUnrouted   + (unrouted   ? 1 : 0),
                nextBySeverity,
                Map.copyOf(nextByRoute),
                nextByService
        );
    }

    private static Map<String, Long> increment(Map<String, Long> map, String key) {
        var next = new HashMap<>(map);
        next.merge(key, 1L, Long::sum);
        return Map.copyOf(next);
    }
}
