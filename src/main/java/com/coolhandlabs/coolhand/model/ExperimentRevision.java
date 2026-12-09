package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * One challenger of a Squishling experiment, per fingerprint.
 *
 * @param fingerprint the challenger's fingerprint
 * @param status {@code running}, {@code concluded} or {@code cancelled}
 * @param trafficPercent the challenger's latest share of traffic, or {@code null}
 * @param registeredAt the first registration's time, or {@code null} until one arrives
 * @param endedAt when it ended, or {@code null}
 */
public record ExperimentRevision(String fingerprint, String status, Double trafficPercent, String registeredAt,
        String endedAt) {

    public static ExperimentRevision fromJson(JsonNode node) {
        Json.requireObject(node, "Experiment revision");
        return new ExperimentRevision(Json.text(node, "fingerprint"), Json.text(node, "status"),
                Json.number(node, "traffic_percent", "Experiment revision"), Json.text(node, "registered_at"),
                Json.text(node, "ended_at"));
    }
}
