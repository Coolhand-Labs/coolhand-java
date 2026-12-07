package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Something about an optimization that needs a reviewer's attention. {@code kind}, {@code message}
 * and {@code createdAt} are always present; the rest depends on the kind, and the server may add new
 * kinds, so {@code kind} is a plain string.
 *
 * @param kind e.g. {@code cross_workload_link} or {@code pr_closed_unmerged}
 * @param message human-readable description
 * @param createdAt ISO 8601 time the warning was raised
 * @param reason {@code cross_workload_link}: why it was raised
 * @param feedbackIds {@code cross_workload_link}: the feedback hashids involved
 * @param feedbackWorkloadIds {@code cross_workload_link}: the workload hashids those feedbacks belong to
 * @param prUrl {@code pr_closed_unmerged}: the closed pull or merge request
 */
public record OptimizationWarning(String kind, String message, String createdAt, Optional<String> reason,
        Optional<List<String>> feedbackIds, Optional<List<String>> feedbackWorkloadIds, Optional<String> prUrl) {

    public static OptimizationWarning fromJson(JsonNode node) {
        return new OptimizationWarning(Json.text(node, "kind"), Json.text(node, "message"), Json.text(node, "created_at"),
                Optional.ofNullable(Json.text(node, "reason")), strings(node.get("feedback_ids")),
                strings(node.get("feedback_workload_ids")), Optional.ofNullable(Json.text(node, "pr_url")));
    }

    private static Optional<List<String>> strings(JsonNode array) {
        if (array == null || !array.isArray()) {
            return Optional.empty();
        }
        List<String> out = new ArrayList<>(array.size());
        array.forEach(n -> out.add(n.asText()));
        return Optional.of(List.copyOf(out));
    }
}
