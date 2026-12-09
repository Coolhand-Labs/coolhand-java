package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.Set;

/**
 * One arm of an experiment.
 *
 * @param key the arm's key, unique within the experiment
 * @param name display name
 * @param role {@code champion} or {@code challenger}
 * @param armType {@code template}, {@code metadata_tag}, {@code bakeoff_champion} or {@code bakeoff_challenger}
 * @param templateId hashid of the template whose traffic is this arm, or {@code null}
 * @param declared for an arm scored on tagged logs, the {@code {"experiment": {"key", "arm"}}} value to
 *     send as {@code declared} on each of its logs; {@code null} otherwise
 * @param additionalProperties fields the API definition does not declare, as the server sent them
 */
public record ExperimentArm(String key, String name, String role, String armType, String templateId,
        JsonNode declared, Map<String, JsonNode> additionalProperties) {
    private static final Set<String> FIELDS = Set.of("key", "name", "role", "arm_type", "template_id", "declared");

    public ExperimentArm {
        additionalProperties = OrderedMaps.copy(additionalProperties);
    }

    public static ExperimentArm fromJson(JsonNode node) {
        Json.requireObject(node, "Experiment arm");
        return new ExperimentArm(Json.text(node, "key"), Json.text(node, "name"), Json.text(node, "role"),
                Json.text(node, "arm_type"), Json.text(node, "template_id"),
                Json.optional(node, "declared").orElse(null), Json.fieldsExcept(node, FIELDS));
    }
}
