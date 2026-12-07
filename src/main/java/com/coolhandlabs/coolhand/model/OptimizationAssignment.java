package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Optional;

/**
 * Who says they are working on a proposed optimization. Only a hint: a {@code stale} assignment has
 * gone unresolved for 7 days or more.
 *
 * @param assignedTo the assignee
 * @param assignedAt ISO 8601 time of the assignment
 * @param daysAgo whole days since the assignment, or {@code null} if the server omitted it
 * @param stale whether the assignment is stale, or {@code null} if the server omitted it
 * @param workItemUrl link to the work item, when one was recorded
 */
public record OptimizationAssignment(OptimizationPerson assignedTo, String assignedAt, Integer daysAgo, Boolean stale,
        Optional<String> workItemUrl) {

    public static OptimizationAssignment fromJson(JsonNode node) {
        JsonNode days = node.get("days_ago");
        return new OptimizationAssignment(OptimizationPerson.fromJson(node.path("assigned_to")),
                Json.text(node, "assigned_at"), days != null && days.isIntegralNumber() ? days.intValue() : null,
                Json.bool(node, "stale"), Optional.ofNullable(Json.text(node, "work_item_url")));
    }
}
