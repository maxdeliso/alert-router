package com.alertrouter.model;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

public record RoutingConfig(
        String id,
        Conditions conditions,
        Target target,
        Integer priority,
        @JsonProperty("suppression_window_seconds") Integer suppressionWindowSeconds,
        @JsonProperty("active_hours") ActiveHours activeHours
) {
    public RoutingConfig {
        if (suppressionWindowSeconds == null) suppressionWindowSeconds = 0;
    }

    public record Conditions(
            List<String> severity,
            List<String> service,
            List<String> group,
            Map<String, String> labels
    ) {}

    public record ActiveHours(
            String timezone,
            String start,
            String end
    ) {}
}
