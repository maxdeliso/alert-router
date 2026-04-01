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

/**
 * Proves suppression windows are driven by alert timestamps, not wall-clock time.
 * All three alerts are posted back-to-back without sleeping.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SuppressionWindowExpiryIntegrationTest {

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

    @BeforeEach
    void reset() throws Exception {
        http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/reset"))
                        .POST(HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        // Route: service=svc-1, priority=10, suppression_window_seconds=300
        http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/routes"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("""
                                {
                                  "id": "suppress-route",
                                  "conditions": { "service": ["svc-1"] },
                                  "target": { "type": "slack", "channel": "#ops" },
                                  "priority": 10,
                                  "suppression_window_seconds": 300
                                }
                                """))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    @Test
    void suppressionWindow_expiresOnAlertTimestamp_notWallClock() throws Exception {
        // a1 at T+0 — should be routed
        JsonNode r1 = post("a1", "2026-04-01T12:00:00Z");
        assertFalse(r1.get("suppressed").asBoolean(), "a1 should be routed");
        assertEquals("suppress-route", r1.get("routed_to").get("route_id").asText());

        // a2 at T+100s — within the 300s window → suppressed
        JsonNode r2 = post("a2", "2026-04-01T12:01:40Z");
        assertTrue(r2.get("suppressed").asBoolean(), "a2 should be suppressed (T+100s < 300s window)");
        assertEquals("suppress-route", r2.get("routed_to").get("route_id").asText());

        // a3 at T+300s — exactly at window boundary → window expired → routed
        JsonNode r3 = post("a3", "2026-04-01T12:05:00Z");
        assertFalse(r3.get("suppressed").asBoolean(), "a3 should be routed (T+300s >= 300s window)");
        assertEquals("suppress-route", r3.get("routed_to").get("route_id").asText());
    }

    private JsonNode post(String id, String timestamp) throws Exception {
        var response = http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/alerts"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("""
                                {
                                  "id": "%s",
                                  "severity": "critical",
                                  "service": "svc-1",
                                  "group": "backend",
                                  "timestamp": "%s"
                                }
                                """.formatted(id, timestamp)))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, response.statusCode());
        return mapper.readTree(response.body());
    }
}
