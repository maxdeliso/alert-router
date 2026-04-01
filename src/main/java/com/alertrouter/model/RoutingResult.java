package com.alertrouter.model;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public record RoutingResult(
        @JsonProperty("alert_id") String alertId,
        @JsonProperty("routed_to") RoutedTo routedTo,
        boolean suppressed,
        @JsonProperty("suppression_reason") String suppressionReason,
        @JsonProperty("matched_routes") List<String> matchedRoutes,
        @JsonProperty("evaluation_details") EvaluationDetails evaluationDetails
) {
    public record RoutedTo(
            @JsonProperty("route_id") String routeId,
            Target target
    ) {}

    public record EvaluationDetails(
            @JsonProperty("total_routes_evaluated") int totalRoutesEvaluated,
            @JsonProperty("routes_matched") int routesMatched,
            @JsonProperty("routes_not_matched") int routesNotMatched,
            @JsonProperty("suppression_applied") boolean suppressionApplied
    ) {}
}
