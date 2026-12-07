package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Who dismissed, completed or was assigned an optimization.
 *
 * @param name display name
 * @param type {@code user} or {@code coolhand}
 */
public record OptimizationPerson(String name, String type) {

    public static OptimizationPerson fromJson(JsonNode node) {
        return new OptimizationPerson(Json.text(node, "name"), Json.text(node, "type"));
    }
}
