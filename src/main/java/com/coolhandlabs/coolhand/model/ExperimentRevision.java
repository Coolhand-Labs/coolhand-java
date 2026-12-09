package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.Set;

/**
 * One challenger of a Squishling experiment, per fingerprint.
 *
 * @param fingerprint the challenger's fingerprint
 * @param status {@code running}, {@code concluded} or {@code cancelled}
 * @param trafficPercent the challenger's latest share of traffic, or {@code null}
 * @param registeredAt the first registration's time, or {@code null} until one arrives
 * @param endedAt when it ended, or {@code null}
 * @param additionalProperties fields the API definition does not declare, as the server sent them
 */
public record ExperimentRevision(String fingerprint, String status, Double trafficPercent, String registeredAt,
        String endedAt, Map<String, JsonNode> additionalProperties) {
    private static final Set<String> FIELDS = Set.of("fingerprint", "status", "traffic_percent", "registered_at",
            "ended_at");

    public ExperimentRevision {
        additionalProperties = OrderedMaps.copy(additionalProperties);
    }

    public static ExperimentRevision fromJson(JsonNode node) {
        Json.requireObject(node, "Experiment revision");
        return new ExperimentRevision(Json.text(node, "fingerprint"), Json.text(node, "status"),
                Json.number(node, "traffic_percent", "Experiment revision"), Json.text(node, "registered_at"),
                Json.text(node, "ended_at"), Json.fieldsExcept(node, FIELDS));
    }
}
