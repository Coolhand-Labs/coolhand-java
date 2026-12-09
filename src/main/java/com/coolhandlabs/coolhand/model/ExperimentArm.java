package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.DeclaredExperiment;
import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * One arm of an {@link Experiment}.
 *
 * @param key the arm's key, unique within the experiment
 * @param name display name
 * @param role {@code champion} or {@code challenger}
 * @param armType {@code template}, {@code metadata_tag}, {@code bakeoff_champion} or {@code bakeoff_challenger}
 * @param templateId hashid of the template whose traffic is this arm, or {@code null}
 * @param declared for an arm scored on tagged logs, the tag to declare on each of its calls
 *     ({@code declared.experiment} on the wire; pass it to {@code DeclaredContext.Builder#experiment}),
 *     otherwise {@code null}
 * @param live the arm's traffic so far; present on the experiment detail only, {@code null} in a list
 *     result
 */
public record ExperimentArm(String key, String name, String role, String armType, String templateId,
        DeclaredExperiment declared, ExperimentArmLive live) {

    public static ExperimentArm fromJson(JsonNode node) {
        JsonNode tag = node.path("declared").path("experiment");
        DeclaredExperiment declared = tag.isObject()
                ? DeclaredExperiment.of(Json.text(tag, "key"), Json.text(tag, "arm"))
                : null;
        JsonNode live = node.get("live");
        return new ExperimentArm(Json.text(node, "key"), Json.text(node, "name"), Json.text(node, "role"),
                Json.text(node, "arm_type"), Json.text(node, "template_id"), declared,
                live != null && live.isObject() ? ExperimentArmLive.fromJson(live) : null);
    }
}
