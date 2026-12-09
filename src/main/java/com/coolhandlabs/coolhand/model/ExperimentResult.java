package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * An experiment's last evaluation. The server sends {@code {}} until the first one has run, so
 * {@code window} and {@code metrics} are empty until then.
 *
 * @param window the traffic it scored
 * @param metrics every metric, each a map of arm key to that arm's score
 * @param additionalProperties fields the API definition does not declare, as the server sent them
 */
public record ExperimentResult(Optional<ExperimentWindow> window, Optional<ExperimentResultMetrics> metrics,
        Map<String, JsonNode> additionalProperties) {
    public static final ExperimentResult NOT_EVALUATED = new ExperimentResult(Optional.empty(), Optional.empty(), Map.of());

    private static final Set<String> FIELDS = Set.of("window", "metrics");

    public ExperimentResult {
        additionalProperties = OrderedMaps.copy(additionalProperties);
    }

    /** Whether an evaluation has run (the server sent {@code window} or {@code metrics}). */
    public boolean isEvaluated() {
        return window.isPresent() || metrics.isPresent();
    }

    public static ExperimentResult fromJson(JsonNode node) {
        Json.requireObject(node, "Experiment result");
        return new ExperimentResult(present(node, "window").map(ExperimentWindow::fromJson),
                present(node, "metrics").map(ExperimentResultMetrics::fromJson), Json.fieldsExcept(node, FIELDS));
    }

    private static Optional<JsonNode> present(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? Optional.empty() : Optional.of(value);
    }
}
