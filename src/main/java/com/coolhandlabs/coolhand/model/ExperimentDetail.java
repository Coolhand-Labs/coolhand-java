package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * One experiment with its last evaluation, as {@code getExperiment} returns it. Fields the API
 * definition does not declare are in {@code summary().additionalProperties()}.
 *
 * @param summary the fields the list returns too
 * @param result the last evaluation; {@link ExperimentResult#isEvaluated()} is false until the first one
 * @param revisions a Squishling experiment's challengers, oldest first; empty for other experiments
 */
public record ExperimentDetail(ExperimentSummary summary, ExperimentResult result, List<ExperimentRevision> revisions) {
    private static final Set<String> FIELDS;

    static {
        Set<String> fields = new HashSet<>(ExperimentSummary.FIELDS);
        fields.add("result");
        fields.add("revisions");
        FIELDS = Set.copyOf(fields);
    }

    public ExperimentDetail {
        revisions = List.copyOf(revisions);
    }

    public static ExperimentDetail fromJson(JsonNode node) {
        Json.requireObject(node, "Experiment");
        JsonNode result = node.get("result");
        return new ExperimentDetail(ExperimentSummary.fromJson(node, FIELDS),
                result == null || result.isNull() ? ExperimentResult.NOT_EVALUATED : ExperimentResult.fromJson(result),
                Json.array(node, "revisions", "Experiment").stream().map(ExperimentRevision::fromJson).toList());
    }
}
