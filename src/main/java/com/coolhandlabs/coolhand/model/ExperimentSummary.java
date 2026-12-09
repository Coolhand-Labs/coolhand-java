package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * An A/B test as {@code listExperiments} returns it. Enum-valued fields are plain strings, so a value
 * the server adds later (or a {@code null}) never fails parsing. See {@code docs/experiments.md}.
 *
 * @param id experiment hashid
 * @param key your key for the experiment, unique within the client
 * @param name display name
 * @param hypothesis hypothesis, or {@code null}
 * @param kind {@code model}, {@code temperature}, {@code provider}, {@code mixed}, {@code prompt},
 *     {@code bakeoff} or {@code custom}
 * @param origin {@code detected}, {@code bakeoff}, {@code api}, {@code admin} or {@code squishling}
 * @param status {@code running}, {@code concluded} or {@code cancelled}
 * @param primaryMetric the metric that decides the winner, e.g. {@code correctness_pass_rate}
 * @param workloadId workload hashid, or {@code null}
 * @param startedAt when traffic starts counting (ISO-8601)
 * @param evaluateAt when the test concludes (ISO-8601)
 * @param endedAt when it ended, or {@code null}
 * @param evaluatedAt when it was last scored, or {@code null}
 * @param verdict {@code winner}, {@code equivalent}, {@code inconclusive}, or {@code null}
 * @param recommendedArmKey the arm to keep, or {@code null}
 * @param arms the arms
 * @param additionalProperties fields the API definition does not declare, as the server sent them
 */
public record ExperimentSummary(String id, String key, String name, String hypothesis, String kind, String origin,
        String status, String primaryMetric, String workloadId, String startedAt, String evaluateAt, String endedAt,
        String evaluatedAt, String verdict, String recommendedArmKey, List<ExperimentArm> arms,
        Map<String, JsonNode> additionalProperties) {

    static final Set<String> FIELDS = Set.of("id", "key", "name", "hypothesis", "kind", "origin", "status",
            "primary_metric", "workload_id", "started_at", "evaluate_at", "ended_at", "evaluated_at", "verdict",
            "recommended_arm_key", "arms");

    public ExperimentSummary {
        arms = List.copyOf(arms);
        additionalProperties = OrderedMaps.copy(additionalProperties);
    }

    public static ExperimentSummary fromJson(JsonNode node) {
        return fromJson(node, FIELDS);
    }

    static ExperimentSummary fromJson(JsonNode node, Set<String> known) {
        Json.requireObject(node, "Experiment");
        return new ExperimentSummary(Json.text(node, "id"), Json.text(node, "key"), Json.text(node, "name"),
                Json.text(node, "hypothesis"), Json.text(node, "kind"), Json.text(node, "origin"),
                Json.text(node, "status"), Json.text(node, "primary_metric"), Json.text(node, "workload_id"),
                Json.text(node, "started_at"), Json.text(node, "evaluate_at"), Json.text(node, "ended_at"),
                Json.text(node, "evaluated_at"), Json.text(node, "verdict"), Json.text(node, "recommended_arm_key"),
                Json.array(node, "arms", "Experiment").stream().map(ExperimentArm::fromJson).toList(),
                Json.fieldsExcept(node, known));
    }
}
