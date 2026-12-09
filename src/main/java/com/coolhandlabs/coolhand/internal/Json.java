package com.coolhandlabs.coolhand.internal;

import com.coolhandlabs.coolhand.CoolhandException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The one {@link ObjectMapper} this library uses. Parsing is strict like {@code JSON.parse}: one
 * document, trailing content is an error (so NDJSON is not silently cut to its first line), and the
 * string/nesting limits are raised so a large captured body parses rather than falling back to text.
 */
public final class Json {
    public static final ObjectMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .disable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)
            .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
            .build();

    static {
        MAPPER.getFactory().setStreamReadConstraints(StreamReadConstraints.builder()
                .maxStringLength(Integer.MAX_VALUE)
                .maxNestingDepth(5_000)
                .maxNumberLength(100_000)
                .build());
    }

    private Json() {}

    public static ObjectNode object() {
        return JsonNodeFactory.instance.objectNode();
    }

    /** Parses {@code text} as exactly one JSON document. */
    public static JsonNode parse(String text) throws JsonProcessingException {
        return MAPPER.readTree(text);
    }

    public static String stringify(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static String pretty(Object value) {
        try {
            return MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static JsonNode toTree(Object value) {
        return MAPPER.valueToTree(value);
    }

    /** Text of a field, or {@code null} when it is absent or JSON null. Numbers become their text. */
    public static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || value.isNull() || value.isMissingNode()) {
            return null;
        }
        return value.isValueNode() ? value.asText() : value.toString();
    }

    public static Boolean bool(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || !value.isBoolean() ? null : value.booleanValue();
    }

    /**
     * A number field, or {@code null} when it is absent or JSON null.
     *
     * @throws CoolhandException if the field holds anything other than a number
     */
    public static Double number(JsonNode node, String field, String noun) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isNumber()) {
            throw new CoolhandException(noun + " response has a non-numeric \"" + field + "\"");
        }
        return value.doubleValue();
    }

    /**
     * A required integer field.
     *
     * @throws CoolhandException if the field is absent, null or not an integer
     */
    public static long integer(JsonNode node, String field, String noun) {
        JsonNode value = node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()) {
            throw new CoolhandException(noun + " response is missing the integer \"" + field + "\"");
        }
        return value.longValue();
    }

    /** {@code node} as an object, or a {@link CoolhandException} naming what it should have been. */
    public static JsonNode requireObject(JsonNode node, String noun) {
        if (node == null || !node.isObject()) {
            throw new CoolhandException(noun + " response was not a JSON object");
        }
        return node;
    }

    /**
     * The elements of an array field; empty when it is absent or JSON null.
     *
     * @throws CoolhandException if the field holds anything other than an array
     */
    public static List<JsonNode> array(JsonNode node, String field, String noun) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return List.of();
        }
        if (!value.isArray()) {
            throw new CoolhandException(noun + " response has a non-array \"" + field + "\"");
        }
        List<JsonNode> out = new ArrayList<>(value.size());
        value.forEach(out::add);
        return out;
    }

    /** The fields of {@code node} whose names are not in {@code known}, in the order they arrived. */
    public static Map<String, JsonNode> fieldsExcept(JsonNode node, Set<String> known) {
        Map<String, JsonNode> out = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> e : node.properties()) {
            if (!known.contains(e.getKey())) {
                out.put(e.getKey(), e.getValue());
            }
        }
        return Collections.unmodifiableMap(out);
    }
}
