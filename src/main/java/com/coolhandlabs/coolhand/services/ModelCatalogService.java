package com.coolhandlabs.coolhand.services;

import com.coolhandlabs.coolhand.internal.JsText;
import com.coolhandlabs.coolhand.model.SearchModelsParams;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The Coolhand model and pricing catalog ({@code /api/v2/inference_apis}): readable with no API key.
 * Anonymous callers are limited to 1 request per minute per IP ({@code 429} beyond that). Only a
 * <b>private</b> API key (the config's, else {@code COOLHAND_API_KEY}) lifts the limit; a public key
 * does not. Pass an empty key to stay anonymous. The whole catalog comes back in one call, so cache
 * the result.
 */
public final class ModelCatalogService extends BaseService {
    private static final String NOUN = "Model catalog";

    /** Anonymous unless {@code COOLHAND_API_KEY} is set. */
    public ModelCatalogService() {
        this(ServiceConfig.builder().build());
    }

    public ModelCatalogService(ServiceConfig config) {
        super(withEnvKey(config), "/api/v2/inference_apis", true);
    }

    /**
     * Every model matching the filters. The endpoint is not paginated: the whole list comes back. Each row
     * includes its {@code slug}, which {@link #getModel(String)} takes.
     */
    public CompletableFuture<List<JsonNode>> searchModelsAsync(SearchModelsParams params) {
        SearchModelsParams p = params == null ? SearchModelsParams.NONE : params;
        Query q = new Query();
        q.ransack(p.predicates());
        q.set("q[source_api_eq]", text(p.sourceApi()))
                .set("q[provider_eq]", text(p.provider()))
                .set("q[model_cont]", text(p.model()))
                .set("q[model_type_eq]", text(p.modelType()))
                .set("q[s]", text(p.sort()))
                .set("capability", joined(p.capability()))
                .set("input_modality", joined(p.inputModality()))
                .set("output_modality", joined(p.outputModality()))
                .set("available_for_bakeoff", p.availableForBakeoff())
                .set("include_deprecated", p.includeDeprecated());
        return getJson(q.appendTo(apiEndpoint), NOUN).thenApply(body -> Services.items(body, NOUN));
    }

    public List<JsonNode> searchModels(SearchModelsParams params) {
        return await(searchModelsAsync(params));
    }

    /** One model by slug, with its full pricing, tiers, edge/downstep models and history. */
    public CompletableFuture<JsonNode> getModelAsync(String slug) {
        return getJson(buildResourceUrl(slug, "getModel: slug must be a non-empty string"), NOUN);
    }

    public JsonNode getModel(String slug) {
        return await(getModelAsync(slug));
    }

    private static String text(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = JsText.trim(value);
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String joined(List<String> values) {
        if (values == null) {
            return null;
        }
        List<String> kept = values.stream().map(ModelCatalogService::text).filter(v -> v != null).toList();
        return kept.isEmpty() ? null : String.join(",", kept);
    }
}
