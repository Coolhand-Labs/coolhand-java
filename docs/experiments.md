# Experiments

Experiments are the client's A/B tests: detected, bakeoff, API-registered, admin and Squishling tests
alike (private API key). Each one is scored every night; `getExperiment` returns the last evaluation.

```java
Page<ExperimentSummary> page = coolhand.listExperiments(ListExperimentsParams.builder()
        .status("running").origin("api").kind("custom").workloadId("dn5nqxsqzk5g").page(1).per(25).build());
ExperimentSummary summary = page.items().get(0);          // newest first, no scores
ExperimentDetail experiment = coolhand.getExperiment(summary.id());
```

- Filters are sent as `status` (`running`, `concluded`, `cancelled`), `origin` (`detected`, `bakeoff`,
  `api`, `admin`, `squishling`), `kind` (`model`, `temperature`, `provider`, `mixed`, `prompt`,
  `bakeoff`, `custom`), `workload_id`, `page` and `per` (default 25, max 100). An unknown filter
  value, or a workload that isn't yours, is a `422`.
- Pagination comes from the `X-Page`/`X-Per-Page`/`X-Total-Count`/`X-Total-Pages` headers.
- A blank id (or `.`/`..`) throws `IllegalArgumentException` before any request. An unknown id, or
  another client's experiment, is a `404` (`CoolhandHttpException.status()`); an invalid or public
  key is a `401`.
- Enum-valued fields (`kind`, `origin`, `status`, `primaryMetric`, `verdict`, an arm's `role` and
  `armType`) are plain strings, so a value the server adds later never fails parsing.

## Reading an evaluation

`result` is `{}` until the first evaluation has run: `isEvaluated()` is false and `window()` and
`metrics()` are empty. After that, `window()` is the traffic it scored and `metrics()` has every
metric as a map of arm key to that arm's score:

```java
experiment.result().metrics().ifPresent(metrics -> {
    metrics.correctnessPassRate().forEach((arm, score) ->
            System.out.println(arm + " " + score.value() + " (" + score.conversions() + "/" + score.n() + ")"));
    metrics.cost().forEach((arm, score) ->
            System.out.println(arm + " " + score.mean() + " ± " + score.stddev() + ", p_winner " + score.pWinner()));
});
```

Every score (`ExperimentArmScore`) has `n`, `value`, `delta` (against the champion), `z`,
`confidence` (`0.9`, `0.95`, `0.99` or `null`), `pWinner` (the probability the arm is best) and
`note` (why a difference wasn't tested: `needs_participants`, `needs_conversions` or `no_variance`).
`n`, and a rate score's `conversions`, are never null.

| metric | score type | adds |
|---|---|---|
| `correctnessPassRate`, `feedback`, `failures` | `ExperimentRateScore` | `conversions` (how many of `n` counted) |
| `correctnessScore`, `cost`, `latency` (ms) | `ExperimentAverageScore` | `mean`, `stddev` (nullable) |

## Fields the server adds later

Fields the server returns that this SDK does not declare are kept, as Jackson `JsonNode`s, in
`additionalProperties()`: on the experiment (`summary().additionalProperties()`), on each arm, on
`result` and its `window`, on each score, on each revision, and on `metrics` for a metric this SDK
does not know. They reach you without an SDK update:

```java
JsonNode assessment = experiment.summary().additionalProperties().get("assessment");
JsonNode agreement = experiment.result().metrics().orElseThrow().additionalProperties().get("agreement_rate");
```

A declared field with the wrong type (a non-numeric score or revision `traffic_percent`, a
non-integer `n`, a score without `n`, or an arm, window, score or revision that is not an object)
throws `CoolhandException` rather than being read as zero, and fails the whole call. A declared
string field is read as text instead: a number becomes its digits, an object or array its JSON text.
