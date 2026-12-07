package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Optional;

/**
 * One optimization as {@code getOptimization} returns it: the list shape plus the agent brief.
 *
 * @param optimization the optimization, as in a list
 * @param agentInstructions a markdown brief, only while {@code status} is {@code proposed}
 */
public record OptimizationDetail(Optimization optimization, Optional<String> agentInstructions) {

    public static OptimizationDetail fromJson(JsonNode node) {
        return new OptimizationDetail(Optimization.fromJson(node), Optional.ofNullable(Json.text(node, "agent_instructions")));
    }
}
