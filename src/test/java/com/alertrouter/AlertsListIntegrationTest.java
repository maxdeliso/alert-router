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

import static org.junit.jupiter.api.Assertions.assertEquals;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AlertsListIntegrationTest {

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
     *   - one route matching severity=critical (priority 10)
     *   - alert-a: critical, payment-api  → routed
     *   - alert-b: warning,  payment-api  → unrouted
     *   - alert-c: info,     auth-service → unrouted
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
                        {"id":"r-list","conditions":{"severity":["critical"]},"target":{"type":"slack","channel":"#ops"},"priority":10}
                        """))
                .build(), HttpResponse.BodyHandlers.ofString());

        postAlert("alert-a", "critical", "payment-api");
        postAlert("alert-b", "warning",  "payment-api");
        postAlert("alert-c", "info",     "auth-service");
    }

    @Test
    void noFilters_returnsAllAlerts() throws Exception {
        JsonNode body = listAlerts("");
        assertEquals(3, body.get("total").asInt());
        assertEquals(3, body.get("alerts").size());
    }

    @Test
    void filterByService_returnsMatchingAlerts() throws Exception {
        JsonNode body = listAlerts("?service=payment-api");
        assertEquals(2, body.get("total").asInt());
    }

    @Test
    void filterBySeverity_returnsMatchingAlerts() throws Exception {
        JsonNode body = listAlerts("?severity=critical");
        assertEquals(1, body.get("total").asInt());
        assertEquals("alert-a", body.get("alerts").get(0).get("alert_id").asText());
    }

    @Test
    void filterByRouted_false_returnsUnroutedAlerts() throws Exception {
        // alert-b (warning) and alert-c (info) are unrouted — no route matches them
        JsonNode body = listAlerts("?routed=false");
        assertEquals(2, body.get("total").asInt());
    }

    @Test
    void filterByRouted_true_returnsRoutedAlerts() throws Exception {
        // alert-a (critical) is routed to r-list
        JsonNode body = listAlerts("?routed=true");
        assertEquals(1, body.get("total").asInt());
        assertEquals("alert-a", body.get("alerts").get(0).get("alert_id").asText());
    }

    @Test
    void filterBySuppressed_false_returnsAll() throws Exception {
        JsonNode body = listAlerts("?suppressed=false");
        assertEquals(3, body.get("total").asInt());
    }

    @Test
    void filterBySuppressed_true_returnsEmpty() throws Exception {
        // No suppressed alerts in the current data set
        JsonNode body = listAlerts("?suppressed=true");
        assertEquals(0, body.get("total").asInt());
    }

    @Test
    void combinedFilters_serviceAndSeverity() throws Exception {
        JsonNode body = listAlerts("?service=payment-api&severity=warning");
        assertEquals(1, body.get("total").asInt());
        assertEquals("alert-b", body.get("alerts").get(0).get("alert_id").asText());
    }

    @Test
    void combinedFilters_serviceAndSeverity_noMatch() throws Exception {
        JsonNode body = listAlerts("?service=auth-service&severity=critical");
        assertEquals(0, body.get("total").asInt());
    }

    private JsonNode listAlerts(String query) throws Exception {
        var response = http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/alerts" + query))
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
