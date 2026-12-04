package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;

/**
 * An experiment (A/B test). Timestamps are ISO 8601 UTC strings; absent fields are {@code null}.
 * {@link #raw()} holds the full record for anything not modelled here.
 *
 * @param id experiment hashid
 * @param key the key it was registered or reported with, unique within the client
 * @param name display name
 * @param hypothesis the hypothesis, or {@code null}
 * @param kind {@code model}, {@code temperature}, {@code provider}, {@code mixed}, {@code prompt},
 *     {@code bakeoff} or {@code custom}
 * @param origin {@code detected}, {@code bakeoff}, {@code api}, {@code admin} or {@code squishling}
 * @param status {@code running}, {@code concluded} or {@code cancelled}
 * @param primaryMetric the metric that decides the winner, e.g. {@code correctness_pass_rate}
 * @param workloadId workload hashid, or {@code null}
 * @param startedAt when its traffic starts counting
 * @param evaluateAt when it concludes
 * @param endedAt when it ended, or {@code null}
 * @param evaluatedAt when it was last scored, or {@code null}
 * @param verdict {@code winner}, {@code equivalent}, {@code inconclusive}, or {@code null}
 * @param recommendedArmKey the arm to keep, or {@code null}
 * @param arms the arms ({@code null} is read as empty; a null element is an
 *     {@link IllegalArgumentException})
 * @param result the last evaluation (free-form: {@code window} and per-metric {@code metrics});
 *     {@code null} in a list result, which leaves it out
 * @param revisions a Squishling experiment's challengers, oldest first; empty for other experiments
 *     and in a list result ({@code null} is read as empty; a null element is an
 *     {@link IllegalArgumentException})
 * @param raw the full JSON record
 */
public record Experiment(
        String id,
        String key,
        String name,
        String hypothesis,
        String kind,
        String origin,
        String status,
        String primaryMetric,
        String workloadId,
        String startedAt,
        String evaluateAt,
        String endedAt,
        String evaluatedAt,
        String verdict,
        String recommendedArmKey,
        List<ExperimentArm> arms,
        JsonNode result,
        List<ExperimentRevision> revisions,
        JsonNode raw) {

    public Experiment {
        arms = Lists.copyWithoutNulls(arms, "Experiment: arms");
        revisions = Lists.copyWithoutNulls(revisions, "Experiment: revisions");
    }

    /** Reads a list item or a single-experiment body. */
    public static Experiment fromJson(JsonNode node) {
        List<ExperimentArm> arms = new ArrayList<>();
        node.path("arms").forEach(arm -> arms.add(ExperimentArm.fromJson(arm)));
        List<ExperimentRevision> revisions = new ArrayList<>();
        node.path("revisions").forEach(revision -> revisions.add(ExperimentRevision.fromJson(revision)));
        JsonNode result = node.get("result");
        return new Experiment(
                Json.text(node, "id"),
                Json.text(node, "key"),
                Json.text(node, "name"),
                Json.text(node, "hypothesis"),
                Json.text(node, "kind"),
                Json.text(node, "origin"),
                Json.text(node, "status"),
                Json.text(node, "primary_metric"),
                Json.text(node, "workload_id"),
                Json.text(node, "started_at"),
                Json.text(node, "evaluate_at"),
                Json.text(node, "ended_at"),
                Json.text(node, "evaluated_at"),
                Json.text(node, "verdict"),
                Json.text(node, "recommended_arm_key"),
                arms,
                result == null || result.isNull() ? null : result,
                revisions,
                node);
    }
}
