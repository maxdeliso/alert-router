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
class ResetIntegrationTest {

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
        postReset();
    }

    @Test
    void reset_returns200WithStatusOk() throws Exception {
        var response = postReset();
        assertEquals(200, response.statusCode());
        assertEquals("ok", mapper.readTree(response.body()).get("status").asText());
    }

    @Test
    void reset_clearsRoutes() throws Exception {
        postRoute("route-r1");
        postReset();

        JsonNode body = mapper.readTree(getRoutes().body());
        assertEquals(0, body.get("routes").size());
    }

    @Test
    void reset_clearsAlerts() throws Exception {
        postAlert("alert-r1");
        postReset();

        var response = http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/alerts/alert-r1"))
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(404, response.statusCode());
    }

    @Test
    void reset_clearsAlertList() throws Exception {
        postAlert("alert-r2");
        postReset();

        JsonNode body = mapper.readTree(http.send(
                HttpRequest.newBuilder().uri(URI.create(baseUrl + "/alerts")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        ).body());
        assertEquals(0, body.get("total").asInt());
    }

    @Test
    void reset_clearsStats() throws Exception {
        postAlert("alert-r3");
        postReset();

        JsonNode stats = mapper.readTree(http.send(
                HttpRequest.newBuilder().uri(URI.create(baseUrl + "/stats")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        ).body());
        assertEquals(0, stats.get("total_alerts_processed").asLong());
        assertEquals(0, stats.get("by_severity").size());
        assertEquals(0, stats.get("by_service").size());
    }

    private HttpResponse<String> postReset() throws Exception {
        return http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/reset"))
                        .POST(HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private HttpResponse<String> getRoutes() throws Exception {
        return http.send(
                HttpRequest.newBuilder().uri(URI.create(baseUrl + "/routes")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private void postRoute(String id) throws Exception {
        http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/routes"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("""
                                {"id":"%s","conditions":{},"target":{"type":"slack","channel":"#ops"},"priority":1}
                                """.formatted(id)))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private void postAlert(String id) throws Exception {
        http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/alerts"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("""
                                {"id":"%s","severity":"warning","service":"svc","group":"g","timestamp":"2026-01-01T00:00:00Z"}
                                """.formatted(id)))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }
}
