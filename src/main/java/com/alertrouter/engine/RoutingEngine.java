package com.alertrouter.engine;

import com.alertrouter.model.Alert;
import com.alertrouter.model.RoutingConfig;
import com.alertrouter.model.RoutingResult;

import java.time.Instant;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Stateless routing evaluator. Accepts an alert and a consistent state snapshot
 * and returns a RoutingResult. No side effects; safe to call concurrently.
 *
 * Route selection:
 *   1. Sort routes by priority descending, then id ascending.
 *   2. Collect all matching routes in that order.
 *   3. The first is the winner.
 *
 * Condition semantics:
 *   - severity    : exact membership
 *   - group       : exact membership
 *   - service     : any configured glob pattern matches (supports * and ?)
 *   - labels      : all configured key/value pairs must be present on the alert
 *   - active_hours: alert timestamp converted to route timezone, boundaries inclusive,
 *                   overnight windows supported
 *
 * Suppression (applied after winner selection):
 *   - per winning route + service pair
 *   - based on alert payload timestamps
 *   - suppressed when alert.timestamp < last_routed_timestamp + window_seconds
 *   - exact expiry boundary is not suppressed
 *   - suppressed alerts do not extend the window
 */
public class RoutingEngine {

    private static final Comparator<RoutingConfig> ROUTE_ORDER =
            Comparator.comparingInt(RoutingConfig::priority).reversed()
                      .thenComparing(RoutingConfig::id);

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    public RoutingResult evaluate(Alert alert, AppState state) {
        List<RoutingConfig> ordered = state.routes().values().stream()
                .sorted(ROUTE_ORDER)
                .toList();

        List<RoutingConfig> matched = ordered.stream()
                .filter(route -> matches(alert, route))
                .toList();

        List<String> matchedIds = matched.stream().map(RoutingConfig::id).toList();
        int total = ordered.size();
        int matchedCount = matched.size();

        if (matched.isEmpty()) {
            return new RoutingResult(alert.id(), null, false, null, matchedIds,
                    new RoutingResult.EvaluationDetails(total, 0, total, false));
        }

        RoutingConfig winner = matched.getFirst();
        RoutingResult.RoutedTo routedTo = new RoutingResult.RoutedTo(winner.id(), winner.target());

        // Suppression check — only for the winning route+service pair
        if (winner.suppressionWindowSeconds() > 0) {
            Instant alertInstant = OffsetDateTime.parse(alert.timestamp()).toInstant();
            Instant lastRouted = state.suppressionWindows()
                    .get(AppState.suppressionKey(winner.id(), alert.service()));
            if (lastRouted != null) {
                Instant windowExpiry = lastRouted.plusSeconds(winner.suppressionWindowSeconds());
                if (alertInstant.isBefore(windowExpiry)) {
                    return new RoutingResult(alert.id(), routedTo, true,
                            "within suppression window for route " + winner.id(),
                            matchedIds,
                            new RoutingResult.EvaluationDetails(total, matchedCount, total - matchedCount, true));
                }
            }
        }

        return new RoutingResult(alert.id(), routedTo, false, null, matchedIds,
                new RoutingResult.EvaluationDetails(total, matchedCount, total - matchedCount, false));
    }

    private static boolean matches(Alert alert, RoutingConfig route) {
        RoutingConfig.Conditions c = route.conditions();
        if (c == null) return true;

        if (c.severity() != null && !c.severity().isEmpty()
                && !c.severity().contains(alert.severity().getValue()))
            return false;

        if (c.group() != null && !c.group().isEmpty()
                && !c.group().contains(alert.group()))
            return false;

        if (c.service() != null && !c.service().isEmpty()
                && c.service().stream().noneMatch(p -> globMatches(p, alert.service())))
            return false;

        if (c.labels() != null && !c.labels().isEmpty()) {
            Map<String, String> alertLabels = alert.labels();
            if (alertLabels == null) return false;
            for (Map.Entry<String, String> required : c.labels().entrySet()) {
                if (!required.getValue().equals(alertLabels.get(required.getKey()))) return false;
            }
        }

        return isWithinActiveHours(alert, route);
    }

    private static boolean isWithinActiveHours(Alert alert, RoutingConfig route) {
        RoutingConfig.ActiveHours ah = route.activeHours();
        if (ah == null || ah.timezone() == null || ah.start() == null || ah.end() == null)
            return true;

        LocalTime alertLocalTime = OffsetDateTime.parse(alert.timestamp())
                .atZoneSameInstant(ZoneId.of(ah.timezone()))
                .toLocalTime();

        LocalTime start = LocalTime.parse(ah.start(), HH_MM);
        LocalTime end   = LocalTime.parse(ah.end(),   HH_MM);

        if (!start.isAfter(end)) {
            // Normal window (e.g., 09:00–17:00): inclusive on both ends
            return !alertLocalTime.isBefore(start) && !alertLocalTime.isAfter(end);
        } else {
            // Overnight window (e.g., 22:00–06:00): matches if >= start OR <= end
            return !alertLocalTime.isBefore(start) || !alertLocalTime.isAfter(end);
        }
    }

    static boolean globMatches(String pattern, String text) {
        StringBuilder regex = new StringBuilder("^");
        for (int i = 0; i < pattern.length(); i++) {
            char ch = pattern.charAt(i);
            if (ch == '*')      regex.append(".*");
            else if (ch == '?') regex.append(".");
            else                regex.append(Pattern.quote(String.valueOf(ch)));
        }
        regex.append("$");
        return text.matches(regex.toString());
    }
}
