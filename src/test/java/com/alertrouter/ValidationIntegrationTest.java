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
class ValidationIntegrationTest {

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
    }

    // -------------------------------------------------------------------------
    // Alerts — timestamp
    // -------------------------------------------------------------------------

    @Test
    void alert_invalidTimestamp_returns400() throws Exception {
        var response = postAlert("""
                {"id":"a1","severity":"critical","service":"svc","group":"g","timestamp":"not-a-date"}
                """);
        assertError(response, 400, "timestamp must be a valid ISO 8601 date-time with offset");
    }

    @Test
    void alert_timestampWithoutOffset_returns400() throws Exception {
        var response = postAlert("""
                {"id":"a1","severity":"critical","service":"svc","group":"g","timestamp":"2026-03-25T14:30:00"}
                """);
        assertError(response, 400, "timestamp must be a valid ISO 8601 date-time with offset");
    }

    @Test
    void alert_timestampDateOnly_returns400() throws Exception {
        var response = postAlert("""
                {"id":"a1","severity":"critical","service":"svc","group":"g","timestamp":"2026-03-25"}
                """);
        assertError(response, 400, "timestamp must be a valid ISO 8601 date-time with offset");
    }

    @Test
    void alert_validTimestampWithZOffset_returns200() throws Exception {
        var response = postAlert("""
                {"id":"a1","severity":"critical","service":"svc","group":"g","timestamp":"2026-03-25T14:30:00Z"}
                """);
        assertEquals(200, response.statusCode());
    }

    @Test
    void alert_validTimestampWithPositiveOffset_returns200() throws Exception {
        var response = postAlert("""
                {"id":"a2","severity":"warning","service":"svc","group":"g","timestamp":"2026-03-25T14:30:00+05:30"}
                """);
        assertEquals(200, response.statusCode());
    }

    // -------------------------------------------------------------------------
    // Routes — target.type
    // -------------------------------------------------------------------------

    @Test
    void route_missingTargetType_returns400() throws Exception {
        var response = postRoute("""
                {"id":"r1","conditions":{},"target":{},"priority":1}
                """);
        assertEquals(400, response.statusCode());
    }

    @Test
    void route_invalidTargetType_returns400() throws Exception {
        var response = postRoute("""
                {"id":"r1","conditions":{},"target":{"type":"sms","number":"+1234"},"priority":1}
                """);
        assertEquals(400, response.statusCode());
    }

    // -------------------------------------------------------------------------
    // Routes — missing type-specific target fields
    // -------------------------------------------------------------------------

    @Test
    void route_slackMissingChannel_returns400() throws Exception {
        var response = postRoute("""
                {"id":"r1","conditions":{},"target":{"type":"slack"},"priority":1}
                """);
        assertError(response, 400, "target.channel is required for slack targets");
    }

    @Test
    void route_emailMissingAddress_returns400() throws Exception {
        var response = postRoute("""
                {"id":"r1","conditions":{},"target":{"type":"email"},"priority":1}
                """);
        assertError(response, 400, "target.address is required for email targets");
    }

    @Test
    void route_pagerdutyMissingServiceKey_returns400() throws Exception {
        var response = postRoute("""
                {"id":"r1","conditions":{},"target":{"type":"pagerduty"},"priority":1}
                """);
        assertError(response, 400, "target.service_key is required for pagerduty targets");
    }

    @Test
    void route_webhookMissingUrl_returns400() throws Exception {
        var response = postRoute("""
                {"id":"r1","conditions":{},"target":{"type":"webhook"},"priority":1}
                """);
        assertError(response, 400, "target.url is required for webhook targets");
    }

    // -------------------------------------------------------------------------
    // Routes — suppression_window_seconds
    // -------------------------------------------------------------------------

    @Test
    void route_negativeSuppressionWindow_returns400() throws Exception {
        var response = postRoute("""
                {"id":"r1","conditions":{},"target":{"type":"slack","channel":"#ops"},"priority":1,"suppression_window_seconds":-1}
                """);
        assertError(response, 400, "suppression_window_seconds must not be negative");
    }

    @Test
    void route_zeroSuppressionWindow_isValid() throws Exception {
        var response = postRoute("""
                {"id":"r1","conditions":{},"target":{"type":"slack","channel":"#ops"},"priority":1,"suppression_window_seconds":0}
                """);
        assertEquals(201, response.statusCode());
    }

    // -------------------------------------------------------------------------
    // Routes — active_hours
    // -------------------------------------------------------------------------

    @Test
    void route_invalidActiveHoursStart_returns400() throws Exception {
        var response = postRoute("""
                {"id":"r1","conditions":{},"target":{"type":"slack","channel":"#ops"},"priority":1,
                 "active_hours":{"timezone":"UTC","start":"9:00","end":"17:00"}}
                """);
        assertError(response, 400, "active_hours.start must be in HH:mm format");
    }

    @Test
    void route_invalidActiveHoursEnd_returns400() throws Exception {
        var response = postRoute("""
                {"id":"r1","conditions":{},"target":{"type":"slack","channel":"#ops"},"priority":1,
                 "active_hours":{"timezone":"UTC","start":"09:00","end":"5pm"}}
                """);
        assertError(response, 400, "active_hours.end must be in HH:mm format");
    }

    @Test
    void route_invalidTimezone_returns400() throws Exception {
        var response = postRoute("""
                {"id":"r1","conditions":{},"target":{"type":"slack","channel":"#ops"},"priority":1,
                 "active_hours":{"timezone":"Not/AZone","start":"09:00","end":"17:00"}}
                """);
        assertError(response, 400, "active_hours.timezone is not a valid IANA timezone");
    }

    @Test
    void route_validActiveHours_returns201() throws Exception {
        var response = postRoute("""
                {"id":"r1","conditions":{},"target":{"type":"slack","channel":"#ops"},"priority":1,
                 "active_hours":{"timezone":"America/New_York","start":"09:00","end":"17:00"}}
                """);
        assertEquals(201, response.statusCode());
    }

    @Test
    void route_activeHoursMissingTimezone_returns400() throws Exception {
        var response = postRoute("""
                {"id":"r1","conditions":{},"target":{"type":"slack","channel":"#ops"},"priority":1,
                 "active_hours":{"start":"09:00","end":"17:00"}}
                """);
        assertError(response, 400, "active_hours.timezone is required");
    }

    @Test
    void route_activeHoursMissingStart_returns400() throws Exception {
        var response = postRoute("""
                {"id":"r1","conditions":{},"target":{"type":"slack","channel":"#ops"},"priority":1,
                 "active_hours":{"timezone":"UTC","end":"17:00"}}
                """);
        assertError(response, 400, "active_hours.start is required");
    }

    @Test
    void route_activeHoursMissingEnd_returns400() throws Exception {
        var response = postRoute("""
                {"id":"r1","conditions":{},"target":{"type":"slack","channel":"#ops"},"priority":1,
                 "active_hours":{"timezone":"UTC","start":"09:00"}}
                """);
        assertError(response, 400, "active_hours.end is required");
    }

    @Test
    void route_activeHoursTimezoneOnly_returns400() throws Exception {
        // Previously accepted and silently acted as always-active — now rejected
        var response = postRoute("""
                {"id":"r1","conditions":{},"target":{"type":"slack","channel":"#ops"},"priority":1,
                 "active_hours":{"timezone":"UTC"}}
                """);
        assertError(response, 400, "active_hours.start is required");
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void assertError(HttpResponse<String> response, int status, String message) throws Exception {
        assertEquals(status, response.statusCode());
        JsonNode body = mapper.readTree(response.body());
        assertEquals(message, body.get("error").asText());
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

    private HttpResponse<String> postRoute(String json) throws Exception {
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
