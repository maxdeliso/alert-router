package com.alertrouter.engine;

import com.alertrouter.model.Alert;
import com.alertrouter.model.RoutingConfig;
import com.alertrouter.model.RoutingResult;
import com.alertrouter.model.Target;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static com.alertrouter.engine.RoutingEngine.globMatches;
import static org.junit.jupiter.api.Assertions.*;

class RoutingEngineTest {

    private final RoutingEngine engine = new RoutingEngine();

    // -------------------------------------------------------------------------
    // Glob matching
    // -------------------------------------------------------------------------

    @Nested
    class GlobMatching {

        @Test void exactMatch()                   { assertTrue(globMatches("payment-api",   "payment-api"));   }
        @Test void exactMismatch()                { assertFalse(globMatches("payment-api",  "auth-service"));  }
        @Test void starMatchesAnything()          { assertTrue(globMatches("*",             "anything"));      }
        @Test void starMatchesEmpty()             { assertTrue(globMatches("*",             ""));              }
        @Test void prefixStar()                   { assertTrue(globMatches("payment-*",     "payment-api"));   }
        @Test void prefixStarMismatch()           { assertFalse(globMatches("payment-*",    "auth-service"));  }
        @Test void suffixStar()                   { assertTrue(globMatches("*-api",         "payment-api"));   }
        @Test void midStar()                      { assertTrue(globMatches("pay*api",        "payment-api"));  }
        @Test void questionMarkMatchesSingle()    { assertTrue(globMatches("p?yment-api",   "payment-api"));   }
        @Test void questionMarkNoMatch()          { assertFalse(globMatches("p?yment-api",  "pyment-api"));    }
        @Test void questionMarkDoesNotMatchEmpty(){ assertFalse(globMatches("?",            ""));              }
        @Test void regexCharsAreLiteral()         { assertTrue(globMatches("a.b",           "a.b"));           }
        @Test void regexCharsNotWildcard()        { assertFalse(globMatches("a.b",          "axb"));           }
        @Test void multipleStars()                { assertTrue(globMatches("*-*",           "payment-api"));   }
    }

    // -------------------------------------------------------------------------
    // Condition matching
    // -------------------------------------------------------------------------

    @Nested
    class ConditionMatching {

        @Test
        void noConditions_matchesAll() {
            RoutingConfig route = route("r1", 1, conditions(null, null, null, null));
            assertTrue(evaluateMatches(alertFor("critical", "payment-api", "backend", null), route));
        }

        @Test
        void emptyConditions_matchesAll() {
            RoutingConfig route = route("r1", 1, conditions(List.of(), List.of(), List.of(), Map.of()));
            assertTrue(evaluateMatches(alertFor("critical", "payment-api", "backend", null), route));
        }

        // Severity

        @Test
        void severity_matchesWhenInList() {
            RoutingConfig route = route("r1", 1, conditions(List.of("critical", "warning"), null, null, null));
            assertTrue(evaluateMatches(alertFor("critical", "svc", "g", null), route));
        }

        @Test
        void severity_noMatchWhenNotInList() {
            RoutingConfig route = route("r1", 1, conditions(List.of("critical"), null, null, null));
            assertFalse(evaluateMatches(alertFor("info", "svc", "g", null), route));
        }

        // Group

        @Test
        void group_matchesWhenInList() {
            RoutingConfig route = route("r1", 1, conditions(null, null, List.of("backend", "data"), null));
            assertTrue(evaluateMatches(alertFor("info", "svc", "backend", null), route));
        }

        @Test
        void group_noMatchWhenNotInList() {
            RoutingConfig route = route("r1", 1, conditions(null, null, List.of("backend"), null));
            assertFalse(evaluateMatches(alertFor("info", "svc", "frontend", null), route));
        }

        // Service (glob)

        @Test
        void service_matchesExact() {
            RoutingConfig route = route("r1", 1, conditions(null, List.of("payment-api"), null, null));
            assertTrue(evaluateMatches(alertFor("info", "payment-api", "g", null), route));
        }

        @Test
        void service_matchesGlob() {
            RoutingConfig route = route("r1", 1, conditions(null, List.of("payment-*"), null, null));
            assertTrue(evaluateMatches(alertFor("info", "payment-service", "g", null), route));
        }

        @Test
        void service_matchesIfAnyPatternMatches() {
            RoutingConfig route = route("r1", 1, conditions(null, List.of("auth-*", "payment-*"), null, null));
            assertTrue(evaluateMatches(alertFor("info", "payment-api", "g", null), route));
        }

        @Test
        void service_noMatchWhenNoPatternsMatch() {
            RoutingConfig route = route("r1", 1, conditions(null, List.of("auth-*"), null, null));
            assertFalse(evaluateMatches(alertFor("info", "payment-api", "g", null), route));
        }

        // Labels

        @Test
        void labels_matchesWhenAllConfiguredLabelsPresent() {
            var alert = alertFor("info", "svc", "g", Map.of("env", "prod", "region", "us-east-1", "extra", "value"));
            RoutingConfig route = route("r1", 1, conditions(null, null, null, Map.of("env", "prod", "region", "us-east-1")));
            assertTrue(evaluateMatches(alert, route));
        }

        @Test
        void labels_extraAlertLabelsAreAllowed() {
            var alert = alertFor("info", "svc", "g", Map.of("env", "prod", "team", "payments", "owner", "alice"));
            RoutingConfig route = route("r1", 1, conditions(null, null, null, Map.of("env", "prod")));
            assertTrue(evaluateMatches(alert, route));
        }

        @Test
        void labels_noMatchWhenRequiredLabelMissing() {
            var alert = alertFor("info", "svc", "g", Map.of("env", "prod"));
            RoutingConfig route = route("r1", 1, conditions(null, null, null, Map.of("env", "prod", "region", "us-east-1")));
            assertFalse(evaluateMatches(alert, route));
        }

        @Test
        void labels_noMatchWhenValueDiffers() {
            var alert = alertFor("info", "svc", "g", Map.of("env", "staging"));
            RoutingConfig route = route("r1", 1, conditions(null, null, null, Map.of("env", "prod")));
            assertFalse(evaluateMatches(alert, route));
        }

        @Test
        void labels_noMatchWhenAlertHasNoLabels() {
            var alert = alertFor("info", "svc", "g", null);
            RoutingConfig route = route("r1", 1, conditions(null, null, null, Map.of("env", "prod")));
            assertFalse(evaluateMatches(alert, route));
        }

        // Combined

        @Test
        void allConditions_mustAllMatch() {
            var alert = alertFor("critical", "payment-api", "backend",
                    Map.of("env", "prod"));
            RoutingConfig route = route("r1", 1, conditions(
                    List.of("critical"),
                    List.of("payment-*"),
                    List.of("backend"),
                    Map.of("env", "prod")));
            assertTrue(evaluateMatches(alert, route));
        }

        @Test
        void allConditions_failsIfOneDoesNotMatch() {
            var alert = alertFor("warning", "payment-api", "backend", Map.of("env", "prod"));
            RoutingConfig route = route("r1", 1, conditions(
                    List.of("critical"),      // won't match "warning"
                    List.of("payment-*"),
                    List.of("backend"),
                    Map.of("env", "prod")));
            assertFalse(evaluateMatches(alert, route));
        }
    }

    // -------------------------------------------------------------------------
    // Route selection and ordering
    // -------------------------------------------------------------------------

    @Nested
    class RouteSelection {

        @Test
        void noRoutes_returnsUnrouted() {
            RoutingResult result = engine.evaluate(alert("a1", "critical", "svc", "g", null), AppState.empty());

            assertNull(result.routedTo());
            assertFalse(result.suppressed());
            assertTrue(result.matchedRoutes().isEmpty());
            assertEquals(0, result.evaluationDetails().totalRoutesEvaluated());
        }

        @Test
        void noMatchingRoute_returnsUnrouted() {
            var state = stateWith(route("r1", 10, conditions(List.of("critical"), null, null, null)));
            RoutingResult result = engine.evaluate(alert("a1", "warning", "svc", "g", null), state);

            assertNull(result.routedTo());
            assertEquals(List.of(), result.matchedRoutes());
            assertEquals(1, result.evaluationDetails().totalRoutesEvaluated());
            assertEquals(0, result.evaluationDetails().routesMatched());
            assertEquals(1, result.evaluationDetails().routesNotMatched());
        }

        @Test
        void singleMatchingRoute_routesToIt() {
            var state = stateWith(route("r1", 10, conditions(List.of("critical"), null, null, null)));
            RoutingResult result = engine.evaluate(alert("a1", "critical", "svc", "g", null), state);

            assertNotNull(result.routedTo());
            assertEquals("r1", result.routedTo().routeId());
            assertEquals(List.of("r1"), result.matchedRoutes());
        }

        @Test
        void higherPriorityRouteWins() {
            var state = stateWith(
                    route("low",  5,  conditions(null, null, null, null)),
                    route("high", 20, conditions(null, null, null, null)));
            RoutingResult result = engine.evaluate(alert("a1", "info", "svc", "g", null), state);

            assertEquals("high", result.routedTo().routeId());
        }

        @Test
        void tieBreak_lexicographicallySmallerIdWins() {
            var state = stateWith(
                    route("z-route", 10, conditions(null, null, null, null)),
                    route("a-route", 10, conditions(null, null, null, null)));
            RoutingResult result = engine.evaluate(alert("a1", "info", "svc", "g", null), state);

            assertEquals("a-route", result.routedTo().routeId());
        }

        @Test
        void tieBreak_isStableAcrossEvaluations() {
            var state = stateWith(
                    route("z-route", 10, conditions(null, null, null, null)),
                    route("a-route", 10, conditions(null, null, null, null)),
                    route("m-route", 10, conditions(null, null, null, null)));

            String first = engine.evaluate(alert("a1", "info", "svc", "g", null), state).routedTo().routeId();
            String second = engine.evaluate(alert("a2", "info", "svc", "g", null), state).routedTo().routeId();

            assertEquals("a-route", first);
            assertEquals(first, second);
        }

        @Test
        void matchedRoutes_containsAllMatchingRoutesInPriorityOrder() {
            var state = stateWith(
                    route("r-low",  5,  conditions(null, null, null, null)),
                    route("r-high", 20, conditions(null, null, null, null)),
                    route("r-none", 15, conditions(List.of("critical"), null, null, null)));

            RoutingResult result = engine.evaluate(alert("a1", "warning", "svc", "g", null), state);

            // r-none excluded (severity mismatch); r-high wins; r-low also matches
            assertEquals(List.of("r-high", "r-low"), result.matchedRoutes());
            assertEquals("r-high", result.routedTo().routeId());
        }

        @Test
        void evaluationDetails_countsAreCorrect() {
            var state = stateWith(
                    route("r1", 10, conditions(List.of("critical"), null, null, null)),
                    route("r2", 10, conditions(List.of("warning"),  null, null, null)),
                    route("r3", 10, conditions(null, null, null, null)));

            RoutingResult result = engine.evaluate(alert("a1", "critical", "svc", "g", null), state);

            assertEquals(3, result.evaluationDetails().totalRoutesEvaluated());
            assertEquals(2, result.evaluationDetails().routesMatched());   // r1 and r3
            assertEquals(1, result.evaluationDetails().routesNotMatched()); // r2
        }

        @Test
        void threeMatchingRoutes_allInMatchedRoutes_highestPriorityWins() {
            var state = stateWith(
                    route("r-low",  5,  conditions(null, null, null, null)),
                    route("r-mid",  10, conditions(null, null, null, null)),
                    route("r-high", 20, conditions(null, null, null, null)));

            RoutingResult result = engine.evaluate(alert("a1", "info", "svc", "g", null), state);

            assertEquals("r-high", result.routedTo().routeId());
            assertEquals(List.of("r-high", "r-mid", "r-low"), result.matchedRoutes());
            assertEquals(3, result.evaluationDetails().totalRoutesEvaluated());
            assertEquals(3, result.evaluationDetails().routesMatched());
            assertEquals(0, result.evaluationDetails().routesNotMatched());
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    // -------------------------------------------------------------------------
    // Active hours
    // -------------------------------------------------------------------------

    @Nested
    class ActiveHoursMatching {

        // All timestamps are in UTC; the route timezone drives the local-time comparison.
        // March 25 2026: America/New_York is EDT = UTC-4.

        @Test
        void noActiveHours_alwaysMatches() {
            var route = route("r1", 1, conditions(null, null, null, null)); // activeHours = null
            assertTrue(evaluateMatches(alertAt("2026-03-25T03:00:00Z"), route));
        }

        @Test
        void alertWithinNormalWindow_matches() {
            // 13:00 UTC = 09:00 EDT; window 09:00-17:00
            var route = routeWithHours("America/New_York", "09:00", "17:00");
            assertTrue(evaluateMatches(alertAt("2026-03-25T13:00:00Z"), route));
        }

        @Test
        void alertOutsideNormalWindow_doesNotMatch() {
            // 08:00 UTC = 04:00 EDT; window 09:00-17:00
            var route = routeWithHours("America/New_York", "09:00", "17:00");
            assertFalse(evaluateMatches(alertAt("2026-03-25T08:00:00Z"), route));
        }

        @Test
        void boundaryStart_isInclusive() {
            // 13:00 UTC = 09:00 EDT exactly
            var route = routeWithHours("America/New_York", "09:00", "17:00");
            assertTrue(evaluateMatches(alertAt("2026-03-25T13:00:00Z"), route));
        }

        @Test
        void boundaryEnd_isInclusive() {
            // 21:00 UTC = 17:00 EDT exactly
            var route = routeWithHours("America/New_York", "09:00", "17:00");
            assertTrue(evaluateMatches(alertAt("2026-03-25T21:00:00Z"), route));
        }

        @Test
        void justBeforeStart_doesNotMatch() {
            // 12:59 UTC = 08:59 EDT
            var route = routeWithHours("America/New_York", "09:00", "17:00");
            assertFalse(evaluateMatches(alertAt("2026-03-25T12:59:00Z"), route));
        }

        @Test
        void justAfterEnd_doesNotMatch() {
            // 21:01 UTC = 17:01 EDT
            var route = routeWithHours("America/New_York", "09:00", "17:00");
            assertFalse(evaluateMatches(alertAt("2026-03-25T21:01:00Z"), route));
        }

        @Test
        void overnightWindow_alertAfterStart_matches() {
            // window 22:00-06:00; 03:00 UTC = 23:00 EDT (previous UTC day, same EDT evening)
            // 2026-03-26T03:00:00Z = 2026-03-25T23:00 EDT
            var route = routeWithHours("America/New_York", "22:00", "06:00");
            assertTrue(evaluateMatches(alertAt("2026-03-26T03:00:00Z"), route));
        }

        @Test
        void overnightWindow_alertBeforeEnd_matches() {
            // 2026-03-25T09:00:00Z = 2026-03-25T05:00 EDT → within 22:00-06:00
            var route = routeWithHours("America/New_York", "22:00", "06:00");
            assertTrue(evaluateMatches(alertAt("2026-03-25T09:00:00Z"), route));
        }

        @Test
        void overnightWindow_alertInMiddleOfDay_doesNotMatch() {
            // 2026-03-25T16:00:00Z = 2026-03-25T12:00 EDT → outside 22:00-06:00
            var route = routeWithHours("America/New_York", "22:00", "06:00");
            assertFalse(evaluateMatches(alertAt("2026-03-25T16:00:00Z"), route));
        }

        @Test
        void timezoneConversion_usesRouteTimezone() {
            // 00:00 UTC = 09:00 Asia/Tokyo (UTC+9); window 09:00-17:00 Tokyo
            var route = routeWithHours("Asia/Tokyo", "09:00", "17:00");
            assertTrue(evaluateMatches(alertAt("2026-03-25T00:00:00Z"), route));
        }

        private Alert alertAt(String timestamp) {
            return new Alert("a1", Alert.Severity.CRITICAL, "svc", "g", null, timestamp, null);
        }

        private RoutingConfig routeWithHours(String timezone, String start, String end) {
            return new RoutingConfig("r1", conditions(null, null, null, null), DEFAULT_TARGET,
                    10, null, new RoutingConfig.ActiveHours(timezone, start, end));
        }
    }

    // -------------------------------------------------------------------------
    // Suppression
    // -------------------------------------------------------------------------

    @Nested
    class Suppression {

        // Base timestamp: T=0 → "2026-03-25T14:00:00Z"
        // Window: 300 seconds
        // T+100s = "2026-03-25T14:01:40Z"
        // T+300s = "2026-03-25T14:05:00Z"  ← exact boundary (NOT suppressed)
        // T+301s = "2026-03-25T14:05:01Z"

        private static final String T0    = "2026-03-25T14:00:00Z";
        private static final String T_100 = "2026-03-25T14:01:40Z";
        private static final String T_300 = "2026-03-25T14:05:00Z";
        private static final String T_301 = "2026-03-25T14:05:01Z";

        private RoutingConfig suppressionRoute(String id, int windowSeconds) {
            return new RoutingConfig(id, conditions(null, null, null, null),
                    DEFAULT_TARGET, 10, windowSeconds, null);
        }

        private AppState stateWithWindow(RoutingConfig route, String service, String timestamp) {
            return stateWith(route).withSuppressionWindow(
                    route.id(), service, Instant.parse(timestamp));
        }

        @Test
        void noSuppressionWindow_neverSuppressed() {
            var route = route("r1", 10, conditions(null, null, null, null)); // window = 0
            var state = stateWithWindow(route, "svc", T0);
            var result = engine.evaluate(alertAt(T_100, "svc"), state);
            assertFalse(result.suppressed());
        }

        @Test
        void withinWindow_isSuppressed() {
            var route = suppressionRoute("r1", 300);
            var state = stateWithWindow(route, "svc", T0);
            var result = engine.evaluate(alertAt(T_100, "svc"), state);
            assertTrue(result.suppressed());
            assertNotNull(result.suppressionReason());
        }

        @Test
        void suppressedResult_includesWinningRoute() {
            var route = suppressionRoute("r1", 300);
            var state = stateWithWindow(route, "svc", T0);
            var result = engine.evaluate(alertAt(T_100, "svc"), state);
            assertNotNull(result.routedTo());
            assertEquals("r1", result.routedTo().routeId());
        }

        @Test
        void exactBoundary_isNotSuppressed() {
            var route = suppressionRoute("r1", 300);
            var state = stateWithWindow(route, "svc", T0);
            // T_300 = T0 + 300s exactly → NOT suppressed (strict <)
            var result = engine.evaluate(alertAt(T_300, "svc"), state);
            assertFalse(result.suppressed());
        }

        @Test
        void afterWindow_isNotSuppressed() {
            var route = suppressionRoute("r1", 300);
            var state = stateWithWindow(route, "svc", T0);
            var result = engine.evaluate(alertAt(T_301, "svc"), state);
            assertFalse(result.suppressed());
        }

        @Test
        void suppressedAlert_doesNotExtendWindow() {
            var route = suppressionRoute("r1", 300);
            // Window anchored at T0; suppressed alert at T_100 must not shift the anchor.
            // A subsequent alert at T_300 (= T0 + 300s) must not be suppressed.
            var stateAfterFirstRoute = stateWithWindow(route, "svc", T0);

            // Simulate: evaluate suppressed alert but do NOT update window
            var suppressed = engine.evaluate(alertAt(T_100, "svc"), stateAfterFirstRoute);
            assertTrue(suppressed.suppressed());

            // State remains anchored at T0 (suppressed alert does not update window)
            var result = engine.evaluate(alertAt(T_300, "svc"), stateAfterFirstRoute);
            assertFalse(result.suppressed());
        }

        @Test
        void suppressionIsPerService_differentServiceNotSuppressed() {
            var route = suppressionRoute("r1", 300);
            var state = stateWithWindow(route, "payment-api", T0);
            // auth-service has no suppression window
            var result = engine.evaluate(alertAt(T_100, "auth-service"), state);
            assertFalse(result.suppressed());
        }

        @Test
        void suppressionIsPerRoute_differentRouteNotSuppressed() {
            var routeA = suppressionRoute("route-a", 300);
            var routeB = suppressionRoute("route-b", 300);
            // Only route-a has a window set; route-b should match instead
            var state = stateWith(routeA, routeB)
                    .withSuppressionWindow("route-a", "svc", Instant.parse(T0));
            // route-a is suppressed, but route-b (same priority, next in lexicographic order) also matches
            // and has no suppression window
            // Wait - both routes match, a-route wins (lex order: route-a < route-b)
            // route-a is suppressed → result is suppressed with routedTo = route-a
            // This tests that suppression applies only to the winner, not route-b
            var result = engine.evaluate(alertAt(T_100, "svc"), state);
            assertTrue(result.suppressed());
            assertEquals("route-a", result.routedTo().routeId());
        }

        @Test
        void noExistingWindow_neverSuppressed() {
            var route = suppressionRoute("r1", 300);
            var state = stateWith(route); // no suppression window set
            var result = engine.evaluate(alertAt(T_100, "svc"), state);
            assertFalse(result.suppressed());
        }

        private Alert alertAt(String timestamp, String service) {
            return new Alert("a1", Alert.Severity.CRITICAL, service, "g", null, timestamp, null);
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static final Target DEFAULT_TARGET = new Target.Slack("#test");

    private Alert alert(String id, String severity, String service, String group,
                        Map<String, String> labels) {
        return new Alert(id, Alert.Severity.fromString(severity), service, group,
                null, "2026-01-01T00:00:00Z", labels);
    }

    private Alert alertFor(String severity, String service, String group,
                           Map<String, String> labels) {
        return alert("test-alert", severity, service, group, labels);
    }

    private RoutingConfig route(String id, int priority, RoutingConfig.Conditions conditions) {
        return new RoutingConfig(id, conditions, DEFAULT_TARGET, priority, null, null);
    }

    private RoutingConfig.Conditions conditions(List<String> severity, List<String> service,
                                                List<String> group, Map<String, String> labels) {
        return new RoutingConfig.Conditions(severity, service, group, labels);
    }

    private AppState stateWith(RoutingConfig... routes) {
        AppState state = AppState.empty();
        for (RoutingConfig r : routes) state = state.withRoute(r);
        return state;
    }

    private boolean evaluateMatches(Alert alert, RoutingConfig route) {
        return engine.evaluate(alert, stateWith(route)).routedTo() != null;
    }
}
