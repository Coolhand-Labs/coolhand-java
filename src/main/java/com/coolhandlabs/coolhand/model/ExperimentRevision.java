package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * One challenger of a Squishling experiment, per fingerprint. Timestamps are ISO 8601 UTC.
 *
 * @param fingerprint the challenger's fingerprint
 * @param status {@code running}, {@code concluded} or {@code cancelled}
 * @param trafficPercent the challenger's latest share of traffic, or {@code null}
 * @param registeredAt the first registration's {@code sent_at}; {@code null} until one arrives
 * @param endedAt when it ended, or {@code null}
 */
public record ExperimentRevision(String fingerprint, String status, Double trafficPercent, String registeredAt,
        String endedAt) {

    public static ExperimentRevision fromJson(JsonNode node) {
        JsonNode traffic = node.get("traffic_percent");
        return new ExperimentRevision(Json.text(node, "fingerprint"), Json.text(node, "status"),
                traffic != null && traffic.isNumber() ? traffic.doubleValue() : null,
                Json.text(node, "registered_at"), Json.text(node, "ended_at"));
    }
}
