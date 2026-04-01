package com.alertrouter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.Javalin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.*;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StatsIntegrationTest {

    private Javalin app;
    private HttpClient http;
    private ObjectMapper mapper;
    private String baseUrl;

    @BeforeAll
    void startServer() {
        app = Main.createApp().start(0);
        baseUrl = "http://localhost:" + app.port();
        http = HttpClient.newHttpClient();
        mapper = new ObjectMapper();
    }

    @AfterAll
    void stopServer() {
        app.stop();
    }

    /**
     * Each test starts with a clean state:
     *   - route r-stats matching severity=critical (priority 10, no suppression window)
     *   - alert-s1: critical, payment-api → routed
     *   - alert-s2: critical, payment-api → routed (no suppression window set)
     *   - alert-s3: warning,  auth-service → unrouted
     */
    @BeforeEach
    void resetAndPopulate() throws Exception {
        http.send(HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/reset"))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(), HttpResponse.BodyHandlers.ofString());

        http.send(HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/routes"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"id":"r-stats","conditions":{"severity":["critical"]},"target":{"type":"slack","channel":"#ops"},"priority":10}
                        """))
                .build(), HttpResponse.BodyHandlers.ofString());

        postAlert("alert-s1", "critical", "payment-api");
        postAlert("alert-s2", "critical", "payment-api");
        postAlert("alert-s3", "warning",  "auth-service");
    }

    @Test
    void stats_returnsExpectedShape() throws Exception {
        JsonNode stats = getStats();

        assertTrue(stats.has("total_alerts_processed"));
        assertTrue(stats.has("total_routed"));
        assertTrue(stats.has("total_suppressed"));
        assertTrue(stats.has("total_unrouted"));
        assertTrue(stats.has("by_severity"));
        assertTrue(stats.has("by_route"));
        assertTrue(stats.has("by_service"));
    }

    @Test
    void stats_totalAlertsProcessed_reflectsSubmittedAlerts() throws Exception {
        assertEquals(3, getStats().get("total_alerts_processed").asLong());
    }

    @Test
    void stats_routedAndUnrouted_countsCorrect() throws Exception {
        JsonNode stats = getStats();
        assertEquals(2, stats.get("total_routed").asLong(),    "two critical alerts should be routed");
        assertEquals(0, stats.get("total_suppressed").asLong(), "no suppression window → none suppressed");
        assertEquals(1, stats.get("total_unrouted").asLong(),  "one warning alert matches no route");
    }

    @Test
    void stats_bySeverity_countsCorrectly() throws Exception {
        JsonNode bySeverity = getStats().get("by_severity");
        assertEquals(2, bySeverity.get("critical").asLong());
        assertEquals(1, bySeverity.get("warning").asLong());
    }

    @Test
    void stats_byService_countsCorrectly() throws Exception {
        JsonNode byService = getStats().get("by_service");
        assertEquals(2, byService.get("payment-api").asLong());
        assertEquals(1, byService.get("auth-service").asLong());
    }

    @Test
    void stats_byRoute_reflectsMatchedRoute() throws Exception {
        JsonNode routeStats = getStats().get("by_route").get("r-stats");
        assertNotNull(routeStats, "r-stats should appear in by_route");
        assertEquals(2, routeStats.get("total_matched").asLong());
        assertEquals(2, routeStats.get("total_routed").asLong());
        assertEquals(0, routeStats.get("total_suppressed").asLong());
    }

    @Test
    void dryRun_doesNotUpdateStats() throws Exception {
        long before = getStats().get("total_alerts_processed").asLong();

        http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/test"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("""
                                {
                                  "id": "alert-dryrun-stats",
                                  "severity": "info",
                                  "service": "test-service",
                                  "group": "backend",
                                  "timestamp": "2026-03-25T14:30:00Z"
                                }
                                """))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );

        long after = getStats().get("total_alerts_processed").asLong();
        assertEquals(before, after, "dry-run must not update stats");
    }

    private JsonNode getStats() throws Exception {
        var response = http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/stats"))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, response.statusCode());
        return mapper.readTree(response.body());
    }

    private void postAlert(String id, String severity, String service) throws Exception {
        http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/alerts"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("""
                                {
                                  "id": "%s",
                                  "severity": "%s",
                                  "service": "%s",
                                  "group": "backend",
                                  "timestamp": "2026-03-25T14:30:00Z"
                                }
                                """.formatted(id, severity, service)))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }
}
