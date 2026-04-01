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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RoutesIntegrationTest {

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
    void createRoute_returns201WithCreatedTrue() throws Exception {
        var response = postRoute("route-create-test", """
                {
                  "id": "route-create-test",
                  "conditions": { "severity": ["critical"] },
                  "target": { "type": "slack", "channel": "#ops" },
                  "priority": 10
                }
                """);

        assertEquals(201, response.statusCode());
        JsonNode body = mapper.readTree(response.body());
        assertEquals("route-create-test", body.get("id").asText());
        assertTrue(body.get("created").asBoolean());
    }

    @Test
    void replaceRoute_returns200WithCreatedFalse() throws Exception {
        String payload = """
                {
                  "id": "route-replace-test",
                  "conditions": { "severity": ["critical"] },
                  "target": { "type": "slack", "channel": "#ops" },
                  "priority": 10
                }
                """;

        postRoute("route-replace-test", payload);
        var response = postRoute("route-replace-test", payload);

        assertEquals(200, response.statusCode());
        JsonNode body = mapper.readTree(response.body());
        assertEquals("route-replace-test", body.get("id").asText());
        assertFalse(body.get("created").asBoolean());
    }

    @Test
    void missingId_returns400() throws Exception {
        var response = postRoute(null, """
                {
                  "conditions": { "severity": ["critical"] },
                  "target": { "type": "slack", "channel": "#ops" },
                  "priority": 10
                }
                """);

        assertEquals(400, response.statusCode());
        assertEquals("id is required", mapper.readTree(response.body()).get("error").asText());
    }

    @Test
    void missingConditions_returns400() throws Exception {
        var response = postRoute(null, """
                {
                  "id": "route-x",
                  "target": { "type": "slack", "channel": "#ops" },
                  "priority": 10
                }
                """);

        assertEquals(400, response.statusCode());
        assertEquals("conditions is required", mapper.readTree(response.body()).get("error").asText());
    }

    @Test
    void missingTarget_returns400() throws Exception {
        var response = postRoute(null, """
                {
                  "id": "route-x",
                  "conditions": { "severity": ["critical"] },
                  "priority": 10
                }
                """);

        assertEquals(400, response.statusCode());
        assertEquals("target is required", mapper.readTree(response.body()).get("error").asText());
    }

    @Test
    void missingPriority_returns400() throws Exception {
        var response = postRoute(null, """
                {
                  "id": "route-x",
                  "conditions": { "severity": ["critical"] },
                  "target": { "type": "slack", "channel": "#ops" }
                }
                """);

        assertEquals(400, response.statusCode());
        assertEquals("priority is required", mapper.readTree(response.body()).get("error").asText());
    }

    @Test
    void listRoutes_returnsRoutesArray() throws Exception {
        postRoute("route-list-test", """
                {
                  "id": "route-list-test",
                  "conditions": { "severity": ["critical"] },
                  "target": { "type": "slack", "channel": "#ops" },
                  "priority": 10
                }
                """);

        var response = getRoutes();

        assertEquals(200, response.statusCode());
        JsonNode body = mapper.readTree(response.body());
        assertTrue(body.get("routes").isArray());
        assertTrue(body.get("routes").size() >= 1);

        boolean found = false;
        for (JsonNode route : body.get("routes")) {
            if ("route-list-test".equals(route.get("id").asText())) {
                found = true;
                break;
            }
        }
        assertTrue(found, "route-list-test should appear in the routes list");
    }

    @Test
    void deleteRoute_returns200WithDeletedTrue() throws Exception {
        postRoute("route-delete-test", """
                {
                  "id": "route-delete-test",
                  "conditions": { "severity": ["critical"] },
                  "target": { "type": "slack", "channel": "#ops" },
                  "priority": 10
                }
                """);

        var response = deleteRoute("route-delete-test");

        assertEquals(200, response.statusCode());
        JsonNode body = mapper.readTree(response.body());
        assertEquals("route-delete-test", body.get("id").asText());
        assertTrue(body.get("deleted").asBoolean());
    }

    @Test
    void deleteRoute_missingId_returns404() throws Exception {
        var response = deleteRoute("route-does-not-exist");

        assertEquals(404, response.statusCode());
        assertEquals("route not found", mapper.readTree(response.body()).get("error").asText());
    }

    private HttpResponse<String> deleteRoute(String id) throws Exception {
        return http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/routes/" + id))
                        .DELETE()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private HttpResponse<String> getRoutes() throws Exception {
        return http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/routes"))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private HttpResponse<String> postRoute(String id, String json) throws Exception {
        return http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/routes"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }
}
