package com.coolhandlabs.coolhand.services;

import com.coolhandlabs.coolhand.model.ExperimentDetail;
import com.coolhandlabs.coolhand.model.ExperimentSummary;
import com.coolhandlabs.coolhand.model.ListExperimentsParams;
import com.coolhandlabs.coolhand.model.Page;
import java.util.concurrent.CompletableFuture;

/** Experiments: the client's A/B tests and their last evaluation ({@code /api/v2/experiments}, private key). */
public final class ExperimentService extends BaseService {
    public ExperimentService(ServiceConfig config) {
        super(config, "/api/v2/experiments");
    }

    /** The client's experiments, newest first. Per-metric scores are only on {@link #getExperiment}. */
    public CompletableFuture<Page<ExperimentSummary>> listExperimentsAsync(ListExperimentsParams params) {
        ListExperimentsParams p = params == null ? ListExperimentsParams.NONE : params;
        Query q = new Query()
                .set("status", p.status())
                .set("origin", p.origin())
                .set("kind", p.kind())
                .set("workload_id", p.workloadId())
                .set("page", p.page())
                .set("per", p.per());
        return listPage(q.appendTo(apiEndpoint), "Experiment", p.page(), p.per())
                .thenApply(page -> new Page<>(page.items().stream().map(ExperimentSummary::fromJson).toList(),
                        page.pagination()));
    }

    public Page<ExperimentSummary> listExperiments(ListExperimentsParams params) {
        return await(listExperimentsAsync(params));
    }

    /**
     * One experiment by hashid, with its last evaluation.
     *
     * @throws IllegalArgumentException if {@code id} is blank, {@code .} or {@code ..}
     */
    public CompletableFuture<ExperimentDetail> getExperimentAsync(String id) {
        String url = buildResourceUrl(id, "getExperiment: id must be a non-empty string");
        return getJson(url, "Experiment").thenApply(ExperimentDetail::fromJson);
    }

    public ExperimentDetail getExperiment(String id) {
        return await(getExperimentAsync(id));
    }
}
