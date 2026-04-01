package com.alertrouter.model;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import java.util.Map;

@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
        @JsonSubTypes.Type(value = Target.Slack.class,     name = "slack"),
        @JsonSubTypes.Type(value = Target.Email.class,     name = "email"),
        @JsonSubTypes.Type(value = Target.PagerDuty.class, name = "pagerduty"),
        @JsonSubTypes.Type(value = Target.Webhook.class,   name = "webhook")
})
public sealed interface Target permits Target.Slack, Target.Email, Target.PagerDuty, Target.Webhook {

    record Slack(String channel) implements Target {}

    record Email(String address) implements Target {}

    record PagerDuty(@JsonProperty("service_key") String serviceKey) implements Target {}

    record Webhook(String url, Map<String, String> headers) implements Target {}
}
