package com.coolhandlabs.coolhand.services;

import com.coolhandlabs.coolhand.model.ApprenticeComparison;
import com.coolhandlabs.coolhand.model.ApprenticeComparisonParams;
import java.util.concurrent.CompletableFuture;

/**
 * Squishling apprentice versus champion comparison ({@code GET /api/v2/apprentice_comparisons}).
 * Needs the client's private API key; the public key is refused with a {@code 401}.
 */
public final class ApprenticeComparisonService extends BaseService {
    public ApprenticeComparisonService(ServiceConfig config) {
        super(config, "/api/v2/apprentice_comparisons");
    }

    /**
     * Compares the apprentice with its champion over a window (default the last 30 days, at most 180).
     * A window with no apprentice calls is a normal result with {@code summary.calls() == 0}.
     * Completes exceptionally with a {@link com.coolhandlabs.coolhand.CoolhandHttpException} on a
     * non-2xx response: {@code 401} (missing or public key), {@code 422} (unknown category or workload,
     * bad window) or {@code 504} (the comparison timed out; shorten the window or pass a workload).
     */
    public CompletableFuture<ApprenticeComparison> getApprenticeComparisonAsync(ApprenticeComparisonParams params) {
        ApprenticeComparisonParams p = params == null ? ApprenticeComparisonParams.NONE : params;
        Query q = new Query()
                .set("workload_id", p.workloadId())
                .set("since", toTimestampParam(p.since()))
                .set("until", toTimestampParam(p.until()))
                .set("category", p.category())
                .set("answer_key", p.answerKey())
                .set("page", p.page())
                .set("per", p.per());
        return getJsonWithHeaders(q.appendTo(apiEndpoint), "Apprentice comparison").thenApply(r -> {
            int count = r.body().path("examples").size();
            return ApprenticeComparison.fromJson(r.body(), paginationFromHeaders(r.headers(), count, p.page(), p.per()));
        });
    }

    /** Blocking {@link #getApprenticeComparisonAsync}; throws what the future completes exceptionally with. */
    public ApprenticeComparison getApprenticeComparison(ApprenticeComparisonParams params) {
        return await(getApprenticeComparisonAsync(params));
    }
}
