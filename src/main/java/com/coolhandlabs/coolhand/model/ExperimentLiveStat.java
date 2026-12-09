package com.coolhandlabs.coolhand.model;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * What one metric of an {@link ExperimentArmLive} counted. {@link #raw()} holds the full object, so a
 * field the server adds later is still reachable.
 *
 * @param n calls counted: successful ones with a price (cost) or a latency
 * @param total sum over those calls, or {@code null} when there are none
 * @param mean mean over those calls, or {@code null} when there are none
 * @param coverage share (0 to 1) of the arm's successful calls that carry the value, so a gap in what
 *     was captured shows here; {@code null} when there are no successful calls
 * @param raw the full JSON object
 */
public record ExperimentLiveStat(long n, Double total, Double mean, Double coverage, JsonNode raw) {

    public static ExperimentLiveStat fromJson(JsonNode node) {
        return new ExperimentLiveStat(node.path("n").asLong(), number(node, "total"), number(node, "mean"),
                number(node, "coverage"), node);
    }

    static Double number(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isNumber() ? value.doubleValue() : null;
    }
}
