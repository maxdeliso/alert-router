package com.alertrouter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.javalin.Javalin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.*;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AlertsIntegrationTest {

    private static final String VALID_ALERT = """
            {
              "id": "alert-1234",
              "severity": "critical",
              "service": "payment-api",
              "group": "backend",
              "description": "Latency p99 > 2s for 5 minutes",
              "timestamp": "2026-03-25T14:30:00Z",
              "labels": { "environment": "production" }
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

    @Test
    void submitAlert_returns200WithRoutingResult() throws Exception {
        var response = postAlert(VALID_ALERT);

        assertEquals(200, response.statusCode());
        JsonNode body = mapper.readTree(response.body());
        assertEquals("alert-1234", body.get("alert_id").asText());
        assertFalse(body.get("suppressed").asBoolean());
        assertTrue(body.get("matched_routes").isArray());
        assertNotNull(body.get("evaluation_details"));
    }

    @Test
    void submitAlert_missingId_returns400() throws Exception {
        var response = postAlert("""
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
    void submitAlert_missingSeverity_returns400() throws Exception {
        var response = postAlert("""
                {
                  "id": "alert-1234",
                  "service": "payment-api",
                  "group": "backend",
                  "timestamp": "2026-03-25T14:30:00Z"
                }
                """);

        assertEquals(400, response.statusCode());
        assertEquals("severity is required", mapper.readTree(response.body()).get("error").asText());
    }

    @Test
    void submitAlert_missingService_returns400() throws Exception {
        var response = postAlert("""
                {
                  "id": "alert-1234",
                  "severity": "critical",
                  "group": "backend",
                  "timestamp": "2026-03-25T14:30:00Z"
                }
                """);

        assertEquals(400, response.statusCode());
        assertEquals("service is required", mapper.readTree(response.body()).get("error").asText());
    }

    @Test
    void submitAlert_missingGroup_returns400() throws Exception {
        var response = postAlert("""
                {
                  "id": "alert-1234",
                  "severity": "critical",
                  "service": "payment-api",
                  "timestamp": "2026-03-25T14:30:00Z"
                }
                """);

        assertEquals(400, response.statusCode());
        assertEquals("group is required", mapper.readTree(response.body()).get("error").asText());
    }

    @Test
    void submitAlert_missingTimestamp_returns400() throws Exception {
        var response = postAlert("""
                {
                  "id": "alert-1234",
                  "severity": "critical",
                  "service": "payment-api",
                  "group": "backend"
                }
                """);

        assertEquals(400, response.statusCode());
        assertEquals("timestamp is required", mapper.readTree(response.body()).get("error").asText());
    }

    @Test
    void submitAlert_invalidSeverity_returns400() throws Exception {
        var response = postAlert("""
                {
                  "id": "alert-1234",
                  "severity": "urgent",
                  "service": "payment-api",
                  "group": "backend",
                  "timestamp": "2026-03-25T14:30:00Z"
                }
                """);

        assertEquals(400, response.statusCode());
    }

    @Test
    void fetchAlert_returnsStoredRoutingResult() throws Exception {
        postAlert(VALID_ALERT);

        var response = getAlert("alert-1234");

        assertEquals(200, response.statusCode());
        JsonNode body = mapper.readTree(response.body());
        assertEquals("alert-1234", body.get("alert_id").asText());
        assertFalse(body.get("suppressed").asBoolean());
        assertNotNull(body.get("evaluation_details"));
    }

    @Test
    void fetchAlert_missingId_returns404() throws Exception {
        var response = getAlert("alert-does-not-exist");

        assertEquals(404, response.statusCode());
        assertEquals("alert not found", mapper.readTree(response.body()).get("error").asText());
    }

    private HttpResponse<String> getAlert(String id) throws Exception {
        return http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/alerts/" + id))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private HttpResponse<String> postAlert(String json) throws Exception {
        return http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/alerts"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }
}
