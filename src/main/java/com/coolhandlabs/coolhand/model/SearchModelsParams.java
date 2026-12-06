package com.coolhandlabs.coolhand.model;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Filters for {@code searchModels}. Every field is optional. The named filters are sent as Ransack
 * predicates ({@code q[source_api_eq]}, {@code q[provider_eq]}, {@code q[model_cont]},
 * {@code q[model_type_eq]}, {@code q[s]}) or as plain parameters; {@code predicates} adds any other
 * Ransack predicate; a named filter wins over a predicate that sets the same key (as in coolhand-node). See
 * {@code docs/model-catalog.md}.
 *
 * @param sourceApi exact source API, e.g. {@code "openai"}
 * @param provider exact provider
 * @param model substring of the model name
 * @param modelType exact model type
 * @param sort Ransack sort expression, e.g. {@code "per_input_cost asc"}
 * @param capability required capabilities, sent comma-joined
 * @param inputModality required input modalities, sent comma-joined
 * @param outputModality required output modalities, sent comma-joined
 * @param availableForBakeoff {@code true} keeps only models available for bake-offs, {@code false} only those that are not
 * @param includeDeprecated {@code false} hides retired models, those past their deprecation date (the server includes
 *        deprecated models by default)
 * @param predicates extra Ransack predicates, each sent as {@code q[<name>]=<value>}; a name must be non-blank and a
 *        value a scalar (string, number or boolean), else {@code IllegalArgumentException}
 */
public record SearchModelsParams(String sourceApi, String provider, String model, String modelType, String sort,
        List<String> capability, List<String> inputModality, List<String> outputModality, Boolean availableForBakeoff,
        Boolean includeDeprecated, Map<String, Object> predicates) {
    public static final SearchModelsParams NONE = builder().build();

    public SearchModelsParams {
        capability = withoutNulls(capability);
        inputModality = withoutNulls(inputModality);
        outputModality = withoutNulls(outputModality);
        Map<String, Object> checked = new LinkedHashMap<>();
        if (predicates != null) {
            predicates.forEach((name, value) -> checked.put(checkedName(name), immutableScalar(name, value)));
        }
        predicates = Collections.unmodifiableMap(checked);
    }

    private static List<String> withoutNulls(List<String> values) {
        return values == null ? null : values.stream().filter(Objects::nonNull).toList();
    }

    private static String checkedName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("predicate: name must be a non-empty string");
        }
        return name;
    }

    private static Object immutableScalar(String name, Object value) {
        if (value instanceof CharSequence text) {
            return text.toString();
        }
        if (value != null && !(value instanceof Number || value instanceof Boolean)) {
            throw new IllegalArgumentException("predicate " + name + ": value must be a string, number or boolean");
        }
        return value;
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Builder for {@link SearchModelsParams}. */
    public static final class Builder {
        private String sourceApi;
        private String provider;
        private String model;
        private String modelType;
        private String sort;
        private List<String> capability;
        private List<String> inputModality;
        private List<String> outputModality;
        private Boolean availableForBakeoff;
        private Boolean includeDeprecated;
        private final Map<String, Object> predicates = new LinkedHashMap<>();

        private Builder() {}

        /** {@code q[source_api_eq]}. */
        public Builder sourceApi(String v) { this.sourceApi = v; return this; }
        /** {@code q[provider_eq]}. */
        public Builder provider(String v) { this.provider = v; return this; }
        /** {@code q[model_cont]}: substring match on the model name. */
        public Builder model(String v) { this.model = v; return this; }
        /** {@code q[model_type_eq]}. */
        public Builder modelType(String v) { this.modelType = v; return this; }
        /** {@code q[s]}: Ransack sort, e.g. {@code "per_input_cost asc"}. */
        public Builder sort(String v) { this.sort = v; return this; }
        /** {@code capability}: models must have all of these, sent comma-joined. */
        public Builder capability(String... v) { this.capability = v == null ? null : Arrays.asList(v); return this; }
        public Builder capability(List<String> v) { this.capability = v; return this; }
        /** {@code input_modality}, sent comma-joined. */
        public Builder inputModality(String... v) { this.inputModality = v == null ? null : Arrays.asList(v); return this; }
        public Builder inputModality(List<String> v) { this.inputModality = v; return this; }
        /** {@code output_modality}, sent comma-joined. */
        public Builder outputModality(String... v) { this.outputModality = v == null ? null : Arrays.asList(v); return this; }
        public Builder outputModality(List<String> v) { this.outputModality = v; return this; }
        /** {@code available_for_bakeoff}. */
        public Builder availableForBakeoff(boolean v) { this.availableForBakeoff = v; return this; }
        /** {@code include_deprecated}. */
        public Builder includeDeprecated(boolean v) { this.includeDeprecated = v; return this; }
        /**
         * Any Ransack predicate the endpoint accepts, e.g. {@code predicate("per_input_cost_lteq", 1)}. The value
         * must be a string, number or boolean.
         */
        public Builder predicate(String name, Object value) { predicates.put(name, value); return this; }

        public SearchModelsParams build() {
            return new SearchModelsParams(sourceApi, provider, model, modelType, sort, capability, inputModality,
                    outputModality, availableForBakeoff, includeDeprecated, predicates);
        }
    }
}
