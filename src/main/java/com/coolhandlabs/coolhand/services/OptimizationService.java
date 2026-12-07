package com.coolhandlabs.coolhand.services;

import com.coolhandlabs.coolhand.CoolhandException;
import com.coolhandlabs.coolhand.model.ListOptimizationsParams;
import com.coolhandlabs.coolhand.model.Optimization;
import com.coolhandlabs.coolhand.model.OptimizationDetail;
import com.coolhandlabs.coolhand.model.Page;
import java.util.concurrent.CompletableFuture;

/**
 * Read access to Coolhand's optimizations ({@code GET /api/v2/optimizations} and
 * {@code GET /api/v2/optimizations/:id}); both need the client's private API key. Linking feedback to an
 * optimization is {@link OptimizationFeedbackLinkService}. Failures throw like the other read services:
 * {@link com.coolhandlabs.coolhand.CoolhandHttpException} with {@code status()} (401, 404, 422, 504) or
 * {@link CoolhandException}.
 */
public final class OptimizationService extends BaseService {
    public OptimizationService(ServiceConfig config) {
        super(config, "/api/v2/optimizations");
    }

    public CompletableFuture<Page<Optimization>> listOptimizationsAsync(ListOptimizationsParams params) {
        ListOptimizationsParams p = params == null ? ListOptimizationsParams.NONE : params;
        Query q = new Query()
                .set("status", p.status())
                .set("optimization_type", p.optimizationType())
                .set("category", p.category())
                .set("template_id", p.templateId())
                .set("workload_id", p.workloadId())
                .set("optimization_id", p.optimizationId())
                .set("search", p.search())
                .set("days_back", p.daysBack())
                .set("sort_by", p.sortBy())
                .set("page", p.page())
                .set("per", p.per());
        return listPage(q.appendTo(apiEndpoint), "Optimization", p.page(), p.per())
                .thenApply(page -> new Page<>(page.items().stream().map(Optimization::fromJson).toList(), page.pagination()));
    }

    public Page<Optimization> listOptimizations(ListOptimizationsParams params) {
        return await(listOptimizationsAsync(params));
    }

    /**
     * One optimization by hashid, with the agent brief while it is {@code proposed}.
     *
     * @throws IllegalArgumentException if {@code id} is blank or a bare {@code .}/{@code ..} segment
     */
    public CompletableFuture<OptimizationDetail> getOptimizationAsync(String id) {
        String url = buildResourceUrl(id, "getOptimization: id must be a non-empty string");
        return getJson(url, "Optimization").thenApply(body -> {
            if (!body.isObject()) {
                throw new CoolhandException("Optimization response was not a JSON object: " + excerpt(body.toString()));
            }
            return OptimizationDetail.fromJson(body);
        });
    }

    public OptimizationDetail getOptimization(String id) {
        return await(getOptimizationAsync(id));
    }
}
