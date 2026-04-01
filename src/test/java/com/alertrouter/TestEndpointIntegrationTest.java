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
class TestEndpointIntegrationTest {

    private static final String VALID_ALERT = """
            {
              "id": "alert-dryrun",
              "severity": "critical",
              "service": "payment-api",
              "group": "backend",
              "timestamp": "2026-03-25T14:30:00Z"
            }
            """;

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

    @Test
    void dryRun_returnsRoutingResultShape() throws Exception {
        var response = postTest(VALID_ALERT);

        assertEquals(200, response.statusCode());
        JsonNode body = mapper.readTree(response.body());
        assertEquals("alert-dryrun", body.get("alert_id").asText());
        assertFalse(body.get("suppressed").asBoolean());
        assertTrue(body.get("matched_routes").isArray());
        assertNotNull(body.get("evaluation_details"));
    }

    @Test
    void dryRun_doesNotStoreAlert() throws Exception {
        postTest(VALID_ALERT);

        var getResponse = http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/alerts/alert-dryrun"))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );

        assertEquals(404, getResponse.statusCode());
    }

    @Test
    void dryRun_doesNotAppearInAlertList() throws Exception {
        postTest(VALID_ALERT);

        var listResponse = http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/alerts"))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );

        assertEquals(200, listResponse.statusCode());
        JsonNode body = mapper.readTree(listResponse.body());
        for (JsonNode alert : body.get("alerts")) {
            assertNotEquals("alert-dryrun", alert.get("alert_id").asText());
        }
    }

    @Test
    void dryRun_missingRequiredField_returns400() throws Exception {
        var response = postTest("""
                {
                  "severity": "critical",
                  "service": "payment-api",
                  "group": "backend",
                  "timestamp": "2026-03-25T14:30:00Z"
                }
                """);

        assertEquals(400, response.statusCode());
        assertEquals("id is required", mapper.readTree(response.body()).get("error").asText());
    }

    @Test
    void dryRun_invalidSeverity_returns400() throws Exception {
        var response = postTest("""
                {
                  "id": "alert-dryrun",
                  "severity": "urgent",
                  "service": "payment-api",
                  "group": "backend",
                  "timestamp": "2026-03-25T14:30:00Z"
                }
                """);

        assertEquals(400, response.statusCode());
    }

    @Test
    void dryRun_doesNotAdvanceSuppressionWindow() throws Exception {
        // Route with a 3600s suppression window
        http.send(HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/routes"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"id":"r-window","conditions":{},"target":{"type":"slack","channel":"#ops"},"priority":10,"suppression_window_seconds":3600}
                        """))
                .build(), HttpResponse.BodyHandlers.ofString());

        // Dry-run evaluates as routed (no window set yet)
        JsonNode dryResult = mapper.readTree(postTest("""
                {"id":"dry-svc","severity":"critical","service":"svc-window","group":"backend","timestamp":"2026-04-01T12:00:00Z"}
                """).body());
        assertFalse(dryResult.get("routed_to").isNull(), "dry-run should evaluate as routed");
        assertFalse(dryResult.get("suppressed").asBoolean());

        // Real POST for the same service — dry-run must not have advanced the window
        var realResponse = http.send(HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/alerts"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"id":"real-svc","severity":"critical","service":"svc-window","group":"backend","timestamp":"2026-04-01T12:00:00Z"}
                        """))
                .build(), HttpResponse.BodyHandlers.ofString());
        JsonNode realResult = mapper.readTree(realResponse.body());
        assertFalse(realResult.get("suppressed").asBoolean(),
                "real alert should be routed — dry-run must not have advanced the suppression window");
        assertFalse(realResult.get("routed_to").isNull());
    }

    private HttpResponse<String> postTest(String json) throws Exception {
        return http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/test"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }
}
