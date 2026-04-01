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
 * Proves evaluation_details counts reflect how many routes matched/did not match,
 * and that the highest-priority matching route wins.
 *
 * Routes:
 *   r1 — severity: critical, priority 10  (matches critical)
 *   r2 — severity: critical, priority  5  (matches critical)
 *   r3 — severity: info,     priority  1  (does not match critical)
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EvaluationDetailsIntegrationTest {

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
        for (var body : new String[]{
                """
                {"id":"r1","conditions":{"severity":["critical"]},"target":{"type":"slack","channel":"#ops"},"priority":10}
                """,
                """
                {"id":"r2","conditions":{"severity":["critical"]},"target":{"type":"slack","channel":"#warn"},"priority":5}
                """,
                """
                {"id":"r3","conditions":{"severity":["info"]},"target":{"type":"slack","channel":"#info"},"priority":1}
                """
        }) {
            http.send(
                    HttpRequest.newBuilder()
                            .uri(URI.create(baseUrl + "/routes"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(body))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
        }
    }

    @Test
    void criticalAlert_evaluationCounts_andWinnerIsHighestPriority() throws Exception {
        JsonNode result = post("eval-critical", "critical");

        JsonNode details = result.get("evaluation_details");
        assertEquals(3, details.get("total_routes_evaluated").asInt());
        assertEquals(2, details.get("routes_matched").asInt());
        assertEquals(1, details.get("routes_not_matched").asInt());

        assertFalse(result.get("routed_to").isNull());
        assertEquals("r1", result.get("routed_to").get("route_id").asText());
        assertFalse(result.get("suppressed").asBoolean());
    }

    @Test
    void infoAlert_noMatchingRoute_allCountedAsNotMatched() throws Exception {
        // No route matches "warning" — r1 and r2 need critical, r3 needs info
        JsonNode result = post("eval-no-match", "warning");

        JsonNode details = result.get("evaluation_details");
        assertEquals(3, details.get("total_routes_evaluated").asInt());
        assertEquals(0, details.get("routes_matched").asInt());
        assertEquals(3, details.get("routes_not_matched").asInt());

        assertTrue(result.get("routed_to").isNull());
        assertFalse(result.get("suppressed").asBoolean());
    }

    private JsonNode post(String id, String severity) throws Exception {
        var response = http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/alerts"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("""
                                {
                                  "id": "%s",
                                  "severity": "%s",
                                  "service": "svc-1",
                                  "group": "backend",
                                  "timestamp": "2026-04-01T12:00:00Z"
                                }
                                """.formatted(id, severity)))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, response.statusCode(), "unexpected status for " + id);
        return mapper.readTree(response.body());
    }
}
