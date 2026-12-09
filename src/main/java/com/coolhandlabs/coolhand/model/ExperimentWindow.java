package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.Set;

/**
 * The traffic an evaluation scored.
 *
 * @param from window start (ISO-8601)
 * @param to window end (ISO-8601)
 * @param additionalProperties fields the API definition does not declare, as the server sent them
 */
public record ExperimentWindow(String from, String to, Map<String, JsonNode> additionalProperties) {
    private static final Set<String> FIELDS = Set.of("from", "to");

    public ExperimentWindow {
        additionalProperties = OrderedMaps.copy(additionalProperties);
    }

    public static ExperimentWindow fromJson(JsonNode node) {
        Json.requireObject(node, "Experiment window");
        return new ExperimentWindow(Json.text(node, "from"), Json.text(node, "to"), Json.fieldsExcept(node, FIELDS));
    }
}
