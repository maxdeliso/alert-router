package com.alertrouter.stats;

import com.alertrouter.model.Alert;
import com.alertrouter.model.RoutingResult;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.stream.Collectors;

public class StatsStore {

    private final LongAdder totalAlertsProcessed = new LongAdder();
    private final LongAdder totalRouted          = new LongAdder();
    private final LongAdder totalSuppressed      = new LongAdder();
    private final LongAdder totalUnrouted        = new LongAdder();

    private final ConcurrentMap<String, LongAdder>   bySeverity = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, LongAdder>   byService  = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, RouteCounters> byRoute  = new ConcurrentHashMap<>();

    public void record(Alert alert, RoutingResult result) {
        totalAlertsProcessed.increment();

        bySeverity.computeIfAbsent(alert.severity().getValue(), k -> new LongAdder()).increment();
        byService.computeIfAbsent(alert.service(), k -> new LongAdder()).increment();

        if (result.suppressed()) {
            totalSuppressed.increment();
        } else if (result.routedTo() != null) {
            totalRouted.increment();
        } else {
            totalUnrouted.increment();
        }

        for (String routeId : result.matchedRoutes()) {
            RouteCounters rc = byRoute.computeIfAbsent(routeId, k -> new RouteCounters());
            rc.totalMatched.increment();
            if (result.suppressed()) {
                rc.totalSuppressed.increment();
            } else if (result.routedTo() != null && routeId.equals(result.routedTo().routeId())) {
                rc.totalRouted.increment();
            }
        }
    }

    public void clear() {
        totalAlertsProcessed.reset();
        totalRouted.reset();
        totalSuppressed.reset();
        totalUnrouted.reset();
        bySeverity.clear();
        byService.clear();
        byRoute.clear();
    }

    public Snapshot snapshot() {
        Map<String, Long> severityMap = bySeverity.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().sum()));

        Map<String, Long> serviceMap = byService.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().sum()));

        Map<String, RouteSnapshot> routeMap = byRoute.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().snapshot()));

        return new Snapshot(
                totalAlertsProcessed.sum(),
                totalRouted.sum(),
                totalSuppressed.sum(),
                totalUnrouted.sum(),
                severityMap,
                routeMap,
                serviceMap
        );
    }

    private static class RouteCounters {
        final LongAdder totalMatched    = new LongAdder();
        final LongAdder totalRouted     = new LongAdder();
        final LongAdder totalSuppressed = new LongAdder();

        RouteSnapshot snapshot() {
            return new RouteSnapshot(totalMatched.sum(), totalRouted.sum(), totalSuppressed.sum());
        }
    }

    public record Snapshot(
            @JsonProperty("total_alerts_processed") long totalAlertsProcessed,
            @JsonProperty("total_routed")            long totalRouted,
            @JsonProperty("total_suppressed")        long totalSuppressed,
            @JsonProperty("total_unrouted")          long totalUnrouted,
            @JsonProperty("by_severity")             Map<String, Long> bySeverity,
            @JsonProperty("by_route")                Map<String, RouteSnapshot> byRoute,
            @JsonProperty("by_service")              Map<String, Long> byService
    ) {}

    public record RouteSnapshot(
            @JsonProperty("total_matched")    long totalMatched,
            @JsonProperty("total_routed")     long totalRouted,
            @JsonProperty("total_suppressed") long totalSuppressed
    ) {}
}
