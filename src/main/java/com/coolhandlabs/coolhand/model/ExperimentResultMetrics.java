package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * Every metric of an evaluation, each a map of arm key to that arm's score. A metric the server sends
 * but the API definition does not declare is kept, unparsed, in {@code additionalProperties}.
 *
 * @param correctnessPassRate correctness pass rate, higher is better
 * @param feedback like rate, higher is better
 * @param failures failure rate, lower is better
 * @param correctnessScore average correctness score, higher is better
 * @param cost average cost per request, lower is better
 * @param latency average latency (ms), lower is better
 * @param additionalProperties metrics the API definition does not declare, as the server sent them
 */
public record ExperimentResultMetrics(Map<String, ExperimentRateScore> correctnessPassRate,
        Map<String, ExperimentRateScore> feedback, Map<String, ExperimentRateScore> failures,
        Map<String, ExperimentAverageScore> correctnessScore, Map<String, ExperimentAverageScore> cost,
        Map<String, ExperimentAverageScore> latency, Map<String, JsonNode> additionalProperties) {
    private static final Set<String> FIELDS = Set.of("correctness_pass_rate", "feedback", "failures", "correctness_score",
            "cost", "latency");

    public ExperimentResultMetrics {
        correctnessPassRate = OrderedMaps.copy(correctnessPassRate);
        feedback = OrderedMaps.copy(feedback);
        failures = OrderedMaps.copy(failures);
        correctnessScore = OrderedMaps.copy(correctnessScore);
        cost = OrderedMaps.copy(cost);
        latency = OrderedMaps.copy(latency);
        additionalProperties = OrderedMaps.copy(additionalProperties);
    }

    public static ExperimentResultMetrics fromJson(JsonNode node) {
        Json.requireObject(node, "Experiment metrics");
        return new ExperimentResultMetrics(
                byArm(node, "correctness_pass_rate", ExperimentRateScore::fromJson),
                byArm(node, "feedback", ExperimentRateScore::fromJson),
                byArm(node, "failures", ExperimentRateScore::fromJson),
                byArm(node, "correctness_score", ExperimentAverageScore::fromJson),
                byArm(node, "cost", ExperimentAverageScore::fromJson),
                byArm(node, "latency", ExperimentAverageScore::fromJson),
                Json.fieldsExcept(node, FIELDS));
    }

    /** A metric's scores by arm key; empty when the server left the metric out. */
    private static <S> Map<String, S> byArm(JsonNode node, String metric, BiFunction<JsonNode, String, S> parse) {
        Map<String, S> out = new LinkedHashMap<>();
        Json.optional(node, metric).ifPresent(arms -> {
            Json.requireObject(arms, "Experiment metric \"" + metric + "\"");
            for (Map.Entry<String, JsonNode> arm : arms.properties()) {
                out.put(arm.getKey(), parse.apply(arm.getValue(), "Experiment score " + metric + "/" + arm.getKey()));
            }
        });
        return out;
    }
}
