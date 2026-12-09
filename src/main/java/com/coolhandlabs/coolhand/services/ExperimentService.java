package com.coolhandlabs.coolhand.services;

import com.coolhandlabs.coolhand.CoolhandHttpException;
import com.coolhandlabs.coolhand.model.Experiment;
import com.coolhandlabs.coolhand.model.ExperimentStatusInfo;
import com.coolhandlabs.coolhand.model.ListExperimentsParams;
import com.coolhandlabs.coolhand.model.Page;
import com.coolhandlabs.coolhand.model.RegisterExperimentArm;
import com.coolhandlabs.coolhand.model.RegisterExperimentParams;
import com.coolhandlabs.coolhand.model.UpdateExperimentParams;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Experiments (A/B tests) at {@code /api/v2/experiments}: list, show (by hashid or by key), register
 * and update with the <b>private</b> key, throwing like the other read services, plus
 * {@link #experimentStatus}, which also works with the ingest key and never throws.
 */
public final class ExperimentService extends BaseService {
    // The server answers the status read with `Cache-Control: max-age=60, private`.
    static final Duration STATUS_CACHE_TTL = Duration.ofSeconds(60);
    // Short enough that a blip, or an experiment this process has just registered, isn't reported
    // unknown for a minute.
    static final Duration FAILED_STATUS_CACHE_TTL = Duration.ofSeconds(5);
    // Callers wait on the status before an assignment, so a hung API must cost seconds, not 30.
    static final Duration STATUS_TIMEOUT = Duration.ofSeconds(5);

    private record CachedStatus(CompletableFuture<Optional<ExperimentStatusInfo>> status, AtomicLong expiresAt) {
        boolean liveAt(long now) {
            return expiresAt.get() - now > 0;
        }
    }

    private final Map<String, CachedStatus> statusCache = new ConcurrentHashMap<>();
    private final LongSupplier nanoClock;

    public ExperimentService(ServiceConfig config) {
        this(config, System::nanoTime);
    }

    ExperimentService(ServiceConfig config, LongSupplier nanoClock) {
        super(config, "/api/v2/experiments");
        this.nanoClock = nanoClock;
    }

    /**
     * The client's experiments, newest first, detected and registered alike. Pagination is read from
     * the {@code X-Page}/{@code X-Per-Page}/{@code X-Total-Count}/{@code X-Total-Pages} headers.
     * List items carry no {@code result}, {@code revisions} or per-arm {@code live}; read one with
     * {@link #getExperiment}.
     */
    public CompletableFuture<Page<Experiment>> listExperimentsAsync(ListExperimentsParams params) {
        ListExperimentsParams p = params == null ? ListExperimentsParams.NONE : params;
        Query q = new Query()
                .set("status", p.status())
                .set("origin", p.origin())
                .set("kind", p.kind())
                .set("workload_id", p.workloadId())
                .set("q", p.q())
                .set("page", p.page())
                .set("per", p.per());
        return listPage(q.appendTo(apiEndpoint), "Experiment", p.page(), p.per())
                .thenApply(page -> new Page<>(page.items().stream().map(Experiment::fromJson).toList(), page.pagination()));
    }

    public Page<Experiment> listExperiments(ListExperimentsParams params) {
        return await(listExperimentsAsync(params));
    }

    /**
     * One experiment by hashid, with its last evaluation ({@code result}) and {@code revisions}.
     * Another client's id is a {@code 404}.
     *
     * @throws IllegalArgumentException if {@code id} is blank or {@code .}/{@code ..}
     */
    public CompletableFuture<Experiment> getExperimentAsync(String id) {
        String url = buildResourceUrl(id, "getExperiment: id must be a non-empty string");
        return getJson(url, "Experiment").thenApply(Experiment::fromJson);
    }

    public Experiment getExperiment(String id) {
        return await(getExperimentAsync(id));
    }

    /**
     * One experiment by the key it was registered with; the same body as {@link #getExperiment}. With
     * the ingest key the server returns only the status fields: use {@link #experimentStatus}.
     *
     * @throws IllegalArgumentException if {@code key} is blank or has an empty, {@code .} or {@code ..}
     *     segment, which this path can't express (read such an experiment by id)
     */
    public CompletableFuture<Experiment> getExperimentByKeyAsync(String key) {
        return getJson(buildByKeyUrl(key, "getExperimentByKey"), "Experiment").thenApply(Experiment::fromJson);
    }

    public Experiment getExperimentByKey(String key) {
        return await(getExperimentByKeyAsync(key));
    }

    /**
     * Registers an A/B test for Coolhand to score nightly. A bad body is a {@code 422} whose message
     * holds {@code {"errors": {field: [messages]}}}.
     *
     * @return the registered experiment, or empty on a dry run (nothing is sent)
     * @throws IllegalArgumentException if {@code params} is null
     */
    public CompletableFuture<Optional<Experiment>> registerExperimentAsync(RegisterExperimentParams params) {
        if (params == null) {
            throw new IllegalArgumentException("registerExperiment: params must not be null");
        }
        Map<String, Object> experiment = new LinkedHashMap<>();
        putIfPresent(experiment, "key", params.key());
        putIfPresent(experiment, "name", params.name());
        putIfPresent(experiment, "hypothesis", params.hypothesis());
        putIfPresent(experiment, "kind", params.kind());
        putIfPresent(experiment, "primary_metric", params.primaryMetric());
        putIfPresent(experiment, "started_at", toTimestampParam(params.startedAt()));
        putIfPresent(experiment, "evaluate_at", toTimestampParam(params.evaluateAt()));
        putIfPresent(experiment, "workload_id", params.workloadId());
        if (params.arms() != null) {
            List<Map<String, Object>> arms = new ArrayList<>();
            for (RegisterExperimentArm arm : params.arms()) {
                Map<String, Object> out = new LinkedHashMap<>();
                putIfPresent(out, "key", arm.key());
                putIfPresent(out, "role", arm.role());
                putIfPresent(out, "name", arm.name());
                putIfPresent(out, "template_id", arm.templateId());
                putIfPresent(out, "template_external_key", arm.templateExternalKey());
                arms.add(out);
            }
            experiment.put("arms", arms);
        }
        if (dryRun) {
            log.info("🚫 DRY RUN: Skipping registerExperiment for key \"" + params.key() + "\"");
            return CompletableFuture.completedFuture(Optional.empty());
        }
        return sendJson(apiEndpoint, "POST", Map.of("experiment", experiment), "Experiment")
                .thenApply(r -> Optional.of(forgetStatus(Experiment.fromJson(r.body()))));
    }

    public Optional<Experiment> registerExperiment(RegisterExperimentParams params) {
        return await(registerExperimentAsync(params));
    }

    /**
     * Changes an experiment's name, hypothesis, {@code evaluateAt} or {@code primaryMetric}, or ends it
     * with {@code status} {@code concluded}/{@code cancelled}. Only the fields given are sent.
     * Reopening an ended test is a {@code 422}.
     *
     * @return the updated experiment, or empty on a dry run (nothing is sent)
     * @throws IllegalArgumentException if {@code id} is blank or {@code .}/{@code ..}, or {@code params} is null
     *     or sets no field
     */
    public CompletableFuture<Optional<Experiment>> updateExperimentAsync(String id, UpdateExperimentParams params) {
        String url = buildResourceUrl(id, "updateExperiment: id must be a non-empty string");
        if (params == null) {
            throw new IllegalArgumentException("updateExperiment: params must not be null");
        }
        Map<String, Object> experiment = new LinkedHashMap<>();
        putIfPresent(experiment, "name", params.name());
        putIfPresent(experiment, "hypothesis", params.hypothesis());
        putIfPresent(experiment, "primary_metric", params.primaryMetric());
        putIfPresent(experiment, "evaluate_at", toTimestampParam(params.evaluateAt()));
        putIfPresent(experiment, "status", params.status());
        // The server answers an empty `experiment` object with a 400, not a 422 naming a field.
        if (experiment.isEmpty()) {
            throw new IllegalArgumentException("updateExperiment: params must set at least one field");
        }
        if (dryRun) {
            log.info("🚫 DRY RUN: Skipping updateExperiment for experiment " + id);
            return CompletableFuture.completedFuture(Optional.empty());
        }
        return sendJson(url, "PATCH", Map.of("experiment", experiment), "Experiment")
                .thenApply(r -> Optional.of(forgetStatus(Experiment.fromJson(r.body()))));
    }

    // A write from this process must not be answered from a status read cached before it.
    private Experiment forgetStatus(Experiment experiment) {
        if (experiment.key() != null) {
            statusCache.remove(experiment.key());
        }
        return experiment;
    }

    public Optional<Experiment> updateExperiment(String id, UpdateExperimentParams params) {
        return await(updateExperimentAsync(id, params));
    }

    /**
     * Whether an experiment, and each of its fingerprints, should still run. Works with the ingest key
     * (which reads only experiments Squishling reported) as well as the private key.
     *
     * <p>An answer is cached per key for 60 seconds (an unknown key or a failure for 5), and concurrent
     * calls for one key share a request, so a caller can ask before every assignment. The request, body
     * included, gives up after 5 seconds, or the configured request timeout if lower.
     *
     * @return the status, or empty for an unknown key, an unusable key, any error or a timeout, which
     *     empty does not tell apart: on empty, callers fall back to the champion. Never completes
     *     exceptionally on its own; each call gets its own future, so cancelling or completing it
     *     affects no other caller.
     */
    public CompletableFuture<Optional<ExperimentStatusInfo>> experimentStatusAsync(String key) {
        long now = nanoClock.getAsLong();
        if (key == null) {
            warn("experimentStatus: key must be a non-empty string");
            return CompletableFuture.completedFuture(Optional.empty());
        }
        CachedStatus live = statusCache.get(key);
        if (live != null && live.liveAt(now)) {
            return live.status().copy();
        }
        statusCache.values().removeIf(entry -> !entry.liveAt(now));
        return statusCache.compute(key, (k, cached) -> {
            if (cached != null && cached.liveAt(now)) {
                return cached;
            }
            AtomicLong expiresAt = new AtomicLong(now + STATUS_CACHE_TTL.toNanos());
            return new CachedStatus(fetchStatus(k, expiresAt), expiresAt);
        }).status().copy();
    }

    /** Cached status entries, expired ones included until the next miss prunes them; for tests. */
    int cachedStatusCount() {
        return statusCache.size();
    }

    /**
     * {@link #experimentStatusAsync}, waited for. Never throws: an interrupt while waiting returns empty
     * with the thread's interrupt flag set again.
     */
    public Optional<ExperimentStatusInfo> experimentStatus(String key) {
        CompletableFuture<Optional<ExperimentStatusInfo>> status = experimentStatusAsync(key);
        try {
            return status.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (ExecutionException e) {
            return Optional.empty(); // fetchStatus handles every failure, so this is unreachable
        }
    }

    private CompletableFuture<Optional<ExperimentStatusInfo>> fetchStatus(String key, AtomicLong expiresAt) {
        Runnable failed = () -> {
            long failedUntil = nanoClock.getAsLong() + FAILED_STATUS_CACHE_TTL.toNanos();
            expiresAt.getAndUpdate(current -> current - failedUntil > 0 ? failedUntil : current);
        };
        CompletableFuture<Optional<ExperimentStatusInfo>> request;
        try {
            Duration timeout = requestTimeout.compareTo(STATUS_TIMEOUT) < 0 ? requestTimeout : STATUS_TIMEOUT;
            request = withDeadline(getJsonWithHeaders(buildByKeyUrl(key, "experimentStatus"), "Experiment", timeout),
                    timeout, "Experiment request failed")
                    .thenApply(r -> {
                        Optional<ExperimentStatusInfo> status = ExperimentStatusInfo.fromJson(r.body());
                        if (status.isEmpty()) {
                            warn("experimentStatus(\"" + key + "\"): unexpected response shape");
                        }
                        return status;
                    });
        } catch (RuntimeException e) {
            request = CompletableFuture.failedFuture(e);
        }
        // HttpClient's futures, and everything chained on them (copy() included), pass cancel(true) back
        // to the request, so the future callers share is a plain one that only this chain completes.
        CompletableFuture<Optional<ExperimentStatusInfo>> shared = new CompletableFuture<>();
        request.handle((status, error) -> {
            if (error != null) {
                Throwable cause = unwrap(error);
                // A 404 is the normal answer for an experiment the server doesn't know (yet).
                if (!(cause instanceof CoolhandHttpException http && http.status() == 404)) {
                    warn("experimentStatus(\"" + key + "\") failed: " + describeError(cause));
                }
                failed.run();
                return Optional.<ExperimentStatusInfo>empty();
            }
            if (status.isEmpty()) {
                failed.run();
            }
            return status;
        }).whenComplete((status, error) -> shared.complete(error == null ? status : Optional.empty()));
        return shared;
    }
}
