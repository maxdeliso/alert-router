package com.alertrouter.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AlertTest {

    private static final ObjectMapper mapper = new ObjectMapper();

    private static final String EXAMPLE = """
            {
              "id": "alert-1234",
              "severity": "critical",
              "service": "payment-api",
              "group": "backend",
              "description": "Latency p99 > 2s for 5 minutes",
              "timestamp": "2026-03-25T14:30:00Z",
              "labels": {
                "region": "us-east-1",
                "environment": "production",
                "team": "payments"
              }
            }
            """;

    @Test
    void deserializesExample() throws Exception {
        Alert alert = mapper.readValue(EXAMPLE, Alert.class);

        assertEquals("alert-1234", alert.id());
        assertEquals(Alert.Severity.CRITICAL, alert.severity());
        assertEquals("payment-api", alert.service());
        assertEquals("backend", alert.group());
        assertEquals("Latency p99 > 2s for 5 minutes", alert.description());
        assertEquals("2026-03-25T14:30:00Z", alert.timestamp());
        assertEquals(3, alert.labels().size());
        assertEquals("us-east-1", alert.labels().get("region"));
        assertEquals("production", alert.labels().get("environment"));
        assertEquals("payments", alert.labels().get("team"));
    }
}
