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
 * End-to-end routing behaviour: condition semantics, priority ordering,
 * deterministic tie-breaking, and matched_routes completeness.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RoutingIntegrationTest {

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
        http.send(HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/reset"))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    // -------------------------------------------------------------------------
    // Empty conditions
    // -------------------------------------------------------------------------

    @Test
    void emptyConditions_matchAllAlerts() throws Exception {
        postRoute("""
                {"id":"catch-all","conditions":{},"target":{"type":"slack","channel":"#all"},"priority":1}
                """);

        JsonNode critical = postAlert("ec-1", "critical", "any-service");
        JsonNode warning  = postAlert("ec-2", "warning",  "other-service");

        assertFalse(critical.get("routed_to").isNull(), "empty conditions should match critical");
        assertEquals("catch-all", critical.get("routed_to").get("route_id").asText());
        assertFalse(warning.get("routed_to").isNull(), "empty conditions should match warning");
    }

    // -------------------------------------------------------------------------
    // Service glob matching
    // -------------------------------------------------------------------------

    @Test
    void serviceGlob_matchesAlertByPattern() throws Exception {
        postRoute("""
                {"id":"payment-route","conditions":{"service":["payment-*"]},"target":{"type":"slack","channel":"#pay"},"priority":1}
                """);

        JsonNode match   = postAlert("sg-1", "critical", "payment-service");
        JsonNode noMatch = postAlert("sg-2", "critical", "auth-service");

        assertFalse(match.get("routed_to").isNull(), "payment-service should match payment-*");
        assertEquals("payment-route", match.get("routed_to").get("route_id").asText());
        assertTrue(noMatch.get("routed_to").isNull(), "auth-service should not match payment-*");
    }

    // -------------------------------------------------------------------------
    // Label matching
    // -------------------------------------------------------------------------

    @Test
    void labelCondition_matchesWhenAllRequiredLabelsPresent() throws Exception {
        postRoute("""
                {"id":"label-route","conditions":{"labels":{"env":"prod","region":"us-east-1"}},"target":{"type":"slack","channel":"#prod"},"priority":1}
                """);

        JsonNode routed = postAlertWithLabels("lbl-1", "critical", "svc",
                "{\"env\":\"prod\",\"region\":\"us-east-1\",\"extra\":\"ok\"}");
        JsonNode unrouted = postAlertWithLabels("lbl-2", "critical", "svc",
                "{\"env\":\"prod\"}");

        assertFalse(routed.get("routed_to").isNull(), "all required labels present should be routed");
        assertEquals("label-route", routed.get("routed_to").get("route_id").asText());
        assertTrue(unrouted.get("routed_to").isNull(), "missing region label should not match");
    }

    // -------------------------------------------------------------------------
    // Priority ordering — all routes match, highest wins, all in matched_routes
    // -------------------------------------------------------------------------

    @Test
    void threeMatchingRoutes_highestPriorityWins_allInMatchedRoutes() throws Exception {
        postRoute("""
                {"id":"r-low","conditions":{},"target":{"type":"slack","channel":"#low"},"priority":5}
                """);
        postRoute("""
                {"id":"r-mid","conditions":{},"target":{"type":"slack","channel":"#mid"},"priority":10}
                """);
        postRoute("""
                {"id":"r-high","conditions":{},"target":{"type":"slack","channel":"#high"},"priority":20}
                """);

        JsonNode result = postAlert("prio-1", "critical", "svc");

        assertEquals("r-high", result.get("routed_to").get("route_id").asText());

        JsonNode matched = result.get("matched_routes");
        assertEquals(3, matched.size(), "all three routes should appear in matched_routes");
        assertEquals("r-high", matched.get(0).asText());
        assertEquals("r-mid",  matched.get(1).asText());
        assertEquals("r-low",  matched.get(2).asText());

        JsonNode details = result.get("evaluation_details");
        assertEquals(3, details.get("total_routes_evaluated").asInt());
        assertEquals(3, details.get("routes_matched").asInt());
        assertEquals(0, details.get("routes_not_matched").asInt());
    }

    // -------------------------------------------------------------------------
    // Equal-priority tie-breaking — lexicographically smaller ID wins
    // -------------------------------------------------------------------------

    @Test
    void equalPriorityTieBreaking_lexicographicallySmallerIdWins() throws Exception {
        postRoute("""
                {"id":"z-route","conditions":{},"target":{"type":"slack","channel":"#z"},"priority":10}
                """);
        postRoute("""
                {"id":"a-route","conditions":{},"target":{"type":"slack","channel":"#a"},"priority":10}
                """);
        postRoute("""
                {"id":"m-route","conditions":{},"target":{"type":"slack","channel":"#m"},"priority":10}
                """);

        JsonNode r1 = postAlert("tie-1", "critical", "svc");
        JsonNode r2 = postAlert("tie-2", "critical", "svc");

        assertEquals("a-route", r1.get("routed_to").get("route_id").asText(),
                "lexicographically smallest ID should win");
        assertEquals("a-route", r2.get("routed_to").get("route_id").asText(),
                "tie-breaking must be deterministic across evaluations");
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void postRoute(String body) throws Exception {
        http.send(HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/routes"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode postAlert(String id, String severity, String service) throws Exception {
        return postAlertWithLabels(id, severity, service, null);
    }

    private JsonNode postAlertWithLabels(String id, String severity, String service, String labelsJson) throws Exception {
        String labels = labelsJson == null ? "" : ",\"labels\":" + labelsJson;
        var response = http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/alerts"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(
                                "{\"id\":\"%s\",\"severity\":\"%s\",\"service\":\"%s\",\"group\":\"backend\",\"timestamp\":\"2026-04-01T12:00:00Z\"%s}"
                                        .formatted(id, severity, service, labels)))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, response.statusCode());
        return mapper.readTree(response.body());
    }
}
