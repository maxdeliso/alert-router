package com.alertrouter.engine;

import com.alertrouter.model.Alert;
import com.alertrouter.model.RoutingConfig;
import com.alertrouter.model.RoutingResult;
import com.alertrouter.model.Target;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that alert publication satisfies the six-step atomic transition:
 *   1. read state snapshot
 *   2-5. evaluate
 *   6. publish alert + result + suppression window + stats as one CAS
 */
class AlertPublicationTest {

    private final RoutingEngine engine = new RoutingEngine();

    // -------------------------------------------------------------------------
    // publishAlert — single-call atomicity
    // -------------------------------------------------------------------------

    @Test
    void publishAlert_updatesAllFourComponents_inOneCall() {
        var route = routeWithWindow("r1", 300);
        var state = AppState.empty().withRoute(route);
        var alert = alert("a1", "2026-03-25T14:00:00Z");
        var result = engine.evaluate(alert, state);

        Instant alertInstant = Instant.parse("2026-03-25T14:00:00Z");
        AppState next = state.publishAlert(alert, result, alertInstant);

        // 1. alert stored
        assertNotNull(next.alerts().get("a1"));
        assertEquals(result, next.alerts().get("a1").result());

        // 2. stats updated
        assertEquals(1, next.stats().totalAlertsProcessed());

        // 3. suppression window advanced (alert was routed, not suppressed)
        assertFalse(result.suppressed());
        assertNotNull(result.routedTo());
        Instant recorded = next.suppressionWindows()
                .get(AppState.suppressionKey("r1", "payment-api"));
        assertEquals(alertInstant, recorded);

        // 4. routes unchanged
        assertEquals(state.routes(), next.routes());
    }

    @Test
    void publishAlert_suppressedAlert_doesNotAdvanceWindow() {
        var route = routeWithWindow("r1", 300);
        Instant t0 = Instant.parse("2026-03-25T14:00:00Z");
        var state = AppState.empty()
                .withRoute(route)
                .withSuppressionWindow("r1", "payment-api", t0);

        // Alert at T+100s — within the 300s window → suppressed
        var alert = alert("a2", "2026-03-25T14:01:40Z");
        Instant alertInstant = Instant.parse("2026-03-25T14:01:40Z");
        var result = engine.evaluate(alert, state);

        assertTrue(result.suppressed());

        AppState next = state.publishAlert(alert, result, alertInstant);

        // Window must still be anchored at T0, not advanced to T+100s
        Instant window = next.suppressionWindows()
                .get(AppState.suppressionKey("r1", "payment-api"));
        assertEquals(t0, window);

        // Stats still updated (suppressed alerts are counted)
        assertEquals(1, next.stats().totalAlertsProcessed());
        assertEquals(1, next.stats().totalSuppressed());
    }

    @Test
    void publishAlert_leavesOriginalStateUnchanged() {
        var route = routeWithWindow("r1", 300);
        var original = AppState.empty().withRoute(route);
        var alert = alert("a1", "2026-03-25T14:00:00Z");
        var result = engine.evaluate(alert, original);

        original.publishAlert(alert, result, Instant.parse("2026-03-25T14:00:00Z"));

        // Original is immutable — must be unchanged
        assertTrue(original.alerts().isEmpty());
        assertEquals(0, original.stats().totalAlertsProcessed());
        assertTrue(original.suppressionWindows().isEmpty());
    }

    // -------------------------------------------------------------------------
    // StateStore CAS — concurrent publication
    // -------------------------------------------------------------------------

    @Test
    void concurrentSubmissions_allAreRecorded() throws InterruptedException {
        var route = new RoutingConfig("r1",
                new RoutingConfig.Conditions(null, null, null, null),
                new Target.Slack("#ops"), 10, 0, null);
        var stateStore = new StateStore();
        stateStore.upsertRoute(route);

        int threads = 8;
        int alertsPerThread = 50;
        var latch = new CountDownLatch(threads);
        var executor = Executors.newFixedThreadPool(threads);

        for (int t = 0; t < threads; t++) {
            int threadId = t;
            executor.submit(() -> {
                latch.countDown();
                try { latch.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                for (int i = 0; i < alertsPerThread; i++) {
                    var a = alert("alert-" + threadId + "-" + i, "2026-01-01T00:00:00Z");
                    Instant instant = Instant.parse("2026-01-01T00:00:00Z");
                    AppState current, next;
                    RoutingResult result;
                    do {
                        current = stateStore.get();
                        result  = engine.evaluate(a, current);
                        next    = current.publishAlert(a, result, instant);
                    } while (!stateStore.compareAndSet(current, next));
                }
            });
        }

        executor.shutdown();
        executor.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS);

        AppState final_ = stateStore.get();
        int expected = threads * alertsPerThread;
        assertEquals(expected, final_.alerts().size());
        assertEquals(expected, final_.stats().totalAlertsProcessed());
    }

    @Test
    void concurrentSubmissions_suppressionWindowIsConsistent() throws InterruptedException {
        // Route with a 60-second suppression window. All alerts share the same
        // service, so only the chronologically first one should be routed;
        // subsequent ones that fall inside the window should be suppressed.
        var route = routeWithWindow("r1", 60);
        var stateStore = new StateStore();
        stateStore.upsertRoute(route);

        int threads = 8;
        var latch = new CountDownLatch(threads);
        var executor = Executors.newFixedThreadPool(threads);
        var results = java.util.Collections.synchronizedList(new ArrayList<RoutingResult>());

        for (int t = 0; t < threads; t++) {
            // All alerts have the same timestamp so they all fall within the window
            // once any one of them sets it
            executor.submit(() -> {
                latch.countDown();
                try { latch.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                var a = alert("alert-" + Thread.currentThread().threadId(), "2026-01-01T00:00:30Z");
                Instant instant = Instant.parse("2026-01-01T00:00:30Z");
                AppState current, next;
                RoutingResult result;
                do {
                    current = stateStore.get();
                    result  = engine.evaluate(a, current);
                    next    = current.publishAlert(a, result, instant);
                } while (!stateStore.compareAndSet(current, next));
                results.add(result);
            });
        }

        executor.shutdown();
        executor.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS);

        long routed     = results.stream().filter(r -> !r.suppressed() && r.routedTo() != null).count();
        long suppressed = results.stream().filter(RoutingResult::suppressed).count();

        // Exactly one alert wins the CAS with no prior window; the rest see a window and are suppressed
        assertEquals(1,           routed,     "exactly one alert should be routed");
        assertEquals(threads - 1, suppressed, "all others should be suppressed");
        assertEquals(1,           stateStore.get().stats().totalRouted());
        assertEquals(threads - 1, stateStore.get().stats().totalSuppressed());
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private Alert alert(String id, String timestamp) {
        return new Alert(id, Alert.Severity.CRITICAL, "payment-api", "backend",
                null, timestamp, null);
    }

    private RoutingConfig routeWithWindow(String id, int windowSeconds) {
        return new RoutingConfig(id,
                new RoutingConfig.Conditions(null, null, null, null),
                new Target.Slack("#ops"), 10, windowSeconds, null);
    }
}
