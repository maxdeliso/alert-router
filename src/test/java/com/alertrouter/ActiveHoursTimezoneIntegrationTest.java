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
 * Proves active-hours matching uses the route's local timezone, not UTC.
 * Route: America/New_York, 09:00–17:00.
 *
 * EST offset (winter): UTC-5  →  09:00 NY = 14:00 UTC
 * EDT offset (summer): UTC-4  →  09:00 NY = 13:00 UTC
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ActiveHoursTimezoneIntegrationTest {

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
        http.send(
                HttpRequest.newBuilder()
                        .uri(URI.create(baseUrl + "/routes"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("""
                                {
                                  "id": "tz-route",
                                  "conditions": {},
                                  "target": { "type": "slack", "channel": "#ops" },
                                  "priority": 10,
                                  "active_hours": {
                                    "timezone": "America/New_York",
                                    "start": "09:00",
                                    "end": "17:00"
                                  }
                                }
                                """))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    // -------------------------------------------------------------------------
    // Basic timezone conversion (April 1 2026 — EDT, UTC-4)
    // -------------------------------------------------------------------------

    @Test
    void activeHours_beforeWindowInNewYork_isUnrouted() throws Exception {
        // 2026-04-01T12:00:00Z = 08:00 NY (EDT) — before 09:00
        JsonNode result = post("tz-basic-before", "2026-04-01T12:00:00Z");
        assertNull(result.get("routed_to").isNull() ? null : result.get("routed_to"),
                "should be unrouted before 09:00 NY");
        assertFalse(result.get("suppressed").asBoolean());
    }

    @Test
    void activeHours_withinWindowInNewYork_isRouted() throws Exception {
        // 2026-04-01T14:00:00Z = 10:00 NY (EDT) — within 09:00–17:00
        JsonNode result = post("tz-basic-within", "2026-04-01T14:00:00Z");
        assertFalse(result.get("routed_to").isNull(), "should be routed at 10:00 NY");
        assertFalse(result.get("suppressed").asBoolean());
    }

    // -------------------------------------------------------------------------
    // DST-sensitive: January (EST, UTC-5) — 09:00 NY = 14:00 UTC
    // -------------------------------------------------------------------------

    @Test
    void activeHours_est_oneMinuteBeforeWindow_isUnrouted() throws Exception {
        // 2026-01-15T13:59:00Z = 08:59 NY (EST)
        JsonNode result = post("tz-est-before", "2026-01-15T13:59:00Z");
        assertNull(result.get("routed_to").isNull() ? null : result.get("routed_to"),
                "should be unrouted at 08:59 NY (EST)");
        assertFalse(result.get("suppressed").asBoolean());
    }

    @Test
    void activeHours_est_exactWindowStart_isRouted() throws Exception {
        // 2026-01-15T14:00:00Z = 09:00 NY (EST)
        JsonNode result = post("tz-est-start", "2026-01-15T14:00:00Z");
        assertFalse(result.get("routed_to").isNull(), "should be routed at 09:00 NY (EST)");
        assertFalse(result.get("suppressed").asBoolean());
    }

    // -------------------------------------------------------------------------
    // DST-sensitive: July (EDT, UTC-4) — 09:00 NY = 13:00 UTC
    // -------------------------------------------------------------------------

    @Test
    void activeHours_edt_oneMinuteBeforeWindow_isUnrouted() throws Exception {
        // 2026-07-15T12:59:00Z = 08:59 NY (EDT)
        JsonNode result = post("tz-edt-before", "2026-07-15T12:59:00Z");
        assertNull(result.get("routed_to").isNull() ? null : result.get("routed_to"),
                "should be unrouted at 08:59 NY (EDT)");
        assertFalse(result.get("suppressed").asBoolean());
    }

    @Test
    void activeHours_edt_exactWindowStart_isRouted() throws Exception {
        // 2026-07-15T13:00:00Z = 09:00 NY (EDT)
        JsonNode result = post("tz-edt-start", "2026-07-15T13:00:00Z");
        assertFalse(result.get("routed_to").isNull(), "should be routed at 09:00 NY (EDT)");
        assertFalse(result.get("suppressed").asBoolean());
    }

    // -------------------------------------------------------------------------
    // Overnight window (America/New_York 22:00–06:00, tested in winter = EST, UTC-5)
    //   22:00 NY = 03:00 UTC next day
    //   06:00 NY = 11:00 UTC
    // -------------------------------------------------------------------------

    @Test
    void activeHours_overnight_alertInWindow_isRouted() throws Exception {
        // Replace tz-route with an overnight window
        http.send(HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/routes"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"id":"tz-route","conditions":{},"target":{"type":"slack","channel":"#ops"},"priority":10,
                         "active_hours":{"timezone":"America/New_York","start":"22:00","end":"06:00"}}
                        """))
                .build(), HttpResponse.BodyHandlers.ofString());

        // 2026-01-15T03:30:00Z = 22:30 NY (EST) — inside 22:00–06:00
        JsonNode result = post("overnight-routed", "2026-01-15T03:30:00Z");
        assertFalse(result.get("routed_to").isNull(), "22:30 NY should be within overnight window");
    }

    @Test
    void activeHours_overnight_alertOutsideWindow_isUnrouted() throws Exception {
        // Replace tz-route with an overnight window
        http.send(HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/routes"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"id":"tz-route","conditions":{},"target":{"type":"slack","channel":"#ops"},"priority":10,
                         "active_hours":{"timezone":"America/New_York","start":"22:00","end":"06:00"}}
                        """))
                .build(), HttpResponse.BodyHandlers.ofString());

        // 2026-01-15T16:00:00Z = 11:00 NY (EST) — outside 22:00–06:00
        JsonNode result = post("overnight-unrouted", "2026-01-15T16:00:00Z");
        assertTrue(result.get("routed_to").isNull(), "11:00 NY should be outside overnight window");
    }

    // -------------------------------------------------------------------------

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
        assertEquals(200, response.statusCode(), "unexpected status for " + id);
        return mapper.readTree(response.body());
    }
}
