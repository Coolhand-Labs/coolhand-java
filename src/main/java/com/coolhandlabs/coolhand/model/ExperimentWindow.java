package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * The traffic an evaluation scored.
 *
 * @param from window start (ISO-8601)
 * @param to window end (ISO-8601)
 */
public record ExperimentWindow(String from, String to) {

    public static ExperimentWindow fromJson(JsonNode node) {
        Json.requireObject(node, "Experiment window");
        return new ExperimentWindow(Json.text(node, "from"), Json.text(node, "to"));
    }
}
