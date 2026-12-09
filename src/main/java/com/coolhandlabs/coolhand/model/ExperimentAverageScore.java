package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.Set;

/**
 * A score on an average metric ({@code correctness_score}, {@code cost}, {@code latency}).
 *
 * @param n requests (or votes, or evals) the arm was scored on
 * @param mean the arm's mean, or {@code null}
 * @param stddev sample standard deviation, or {@code null}
 * @param value the arm's mean, or {@code null} when {@code n} is 0
 * @param delta {@code value} minus the champion's; {@code null} for the champion
 * @param z z-score against the champion; {@code null} for the champion or untested
 * @param confidence {@code 0.9}, {@code 0.95}, {@code 0.99}, or {@code null}
 * @param pWinner probability this arm is the best; {@code null} until every arm has data
 * @param note why the difference wasn't tested, or {@code null}
 * @param additionalProperties fields the API definition does not declare, as the server sent them
 */
public record ExperimentAverageScore(long n, Double mean, Double stddev, Double value, Double delta, Double z,
        Double confidence, Double pWinner, String note, Map<String, JsonNode> additionalProperties)
        implements ExperimentArmScore {
    private static final String NOUN = "Experiment score";
    private static final Set<String> FIELDS = Set.of("n", "mean", "stddev", "value", "delta", "z", "confidence",
            "p_winner", "note");

    public ExperimentAverageScore {
        additionalProperties = OrderedMaps.copy(additionalProperties);
    }

    public static ExperimentAverageScore fromJson(JsonNode node) {
        Json.requireObject(node, NOUN);
        return new ExperimentAverageScore(Json.integer(node, "n", NOUN), Json.number(node, "mean", NOUN),
                Json.number(node, "stddev", NOUN), Json.number(node, "value", NOUN), Json.number(node, "delta", NOUN),
                Json.number(node, "z", NOUN), Json.number(node, "confidence", NOUN), Json.number(node, "p_winner", NOUN),
                Json.text(node, "note"), Json.fieldsExcept(node, FIELDS));
    }
}
