package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;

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
 */
public record ExperimentArm(String key, String name, String role, String armType, String templateId,
        JsonNode declared) {

    public static ExperimentArm fromJson(JsonNode node) {
        Json.requireObject(node, "Experiment arm");
        JsonNode declared = node.get("declared");
        return new ExperimentArm(Json.text(node, "key"), Json.text(node, "name"), Json.text(node, "role"),
                Json.text(node, "arm_type"), Json.text(node, "template_id"),
                declared == null || declared.isNull() ? null : declared);
    }
}
