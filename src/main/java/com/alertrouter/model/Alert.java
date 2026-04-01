package com.alertrouter.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Map;

public record Alert(
        String id,
        Severity severity,
        String service,
        String group,
        String description,
        String timestamp,
        Map<String, String> labels
) {
    public enum Severity {
        CRITICAL("critical"),
        WARNING("warning"),
        INFO("info");

        private final String value;

        Severity(String value) {
            this.value = value;
        }

        @JsonValue
        public String getValue() {
            return value;
        }

        @JsonCreator
        public static Severity fromString(String value) {
            for (Severity s : values()) {
                if (s.value.equalsIgnoreCase(value)) {
                    return s;
                }
            }
            throw new IllegalArgumentException("Unknown severity: " + value);
        }
    }
}
