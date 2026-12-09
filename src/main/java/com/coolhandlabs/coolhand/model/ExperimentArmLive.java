package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * An arm's traffic so far, counted from its logs the way the next score will count them. Only the
 * experiment detail carries it ({@code getExperiment}, {@code getExperimentByKey}, and what
 * {@code registerExperiment} and {@code updateExperiment} return), not the list. Timestamps are ISO
 * 8601 UTC strings. {@link #raw()} holds the full object, so a field the server adds later is still
 * reachable.
 *
 * @param asOf when this was computed
 * @param exposures exposures Squishling reported for the arm; {@code null} unless the experiment comes
 *     from Squishling, and {@code 0} means registered but none received yet
 * @param firstExposureAt the first reported exposure, or {@code null}
 * @param latestExposureAt the latest reported exposure, or {@code null}
 * @param calls the arm's logs as the score counts them: inside the window, or a bakeoff's whole sample
 * @param failures how many of those calls failed
 * @param cost what the arm's calls cost
 * @param latencyMs the arm's call latency in milliseconds ({@code latency_ms} on the wire)
 * @param raw the full JSON object
 */
public record ExperimentArmLive(String asOf, Long exposures, String firstExposureAt, String latestExposureAt,
        long calls, long failures, ExperimentLiveStat cost, ExperimentLiveStat latencyMs, JsonNode raw) {

    public static ExperimentArmLive fromJson(JsonNode node) {
        JsonNode exposures = node.get("exposures");
        return new ExperimentArmLive(Json.text(node, "as_of"),
                exposures != null && exposures.isNumber() ? exposures.longValue() : null,
                Json.text(node, "first_exposure_at"), Json.text(node, "latest_exposure_at"),
                node.path("calls").asLong(), node.path("failures").asLong(),
                ExperimentLiveStat.fromJson(node.path("cost")), ExperimentLiveStat.fromJson(node.path("latency_ms")),
                node);
    }
}
