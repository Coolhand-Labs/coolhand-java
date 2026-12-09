# Experiments (A/B Tests)

Coolhand tracks A/B tests ("experiments"): ones it detects in your traffic, ones you register over
the API, and ones Squishling runs on live calls. Coolhand scores each one nightly against its
`primary_metric` and records a verdict. The SDK covers three parts:

- **Register, read and end** experiments with your **private** API key.
- **The experiment service** (`coolhand.experiments()`): sends Squishling's registrations,
  exposures and endings in batches with the ingest (public) key, and `experimentStatus` checks
  whether an experiment should still run.
- **Experiment tags** on captured logs, so an arm can be scored on the calls you tag with it.

## Register, read and end (private API key)

```java
Coolhand coolhand = new Coolhand(CoolhandOptions.builder().apiKey(System.getenv("COOLHAND_PRIVATE_API_KEY")).build());

Experiment experiment = coolhand.registerExperiment(RegisterExperimentParams.builder()
        .key("checkout-copy")
        .name("Shorter checkout copy")
        .hypothesis("Shorter copy gets better feedback")
        .primaryMetric("feedback")
        .evaluateAt(Instant.parse("2026-12-21T00:00:00Z"))
        .arms(RegisterExperimentArm.champion("control").withTemplateId("tmpl_hashid"),
              RegisterExperimentArm.challenger("short"))      // scored on the logs you tag with it
        .build()).orElseThrow();                              // empty only on a dry run

Page<Experiment> running = coolhand.listExperiments(ListExperimentsParams.builder().status("running").per(50).build());
Experiment byKey = coolhand.getExperimentByKey("checkout-copy");
Experiment same = coolhand.getExperiment(experiment.id());
coolhand.updateExperiment(experiment.id(), UpdateExperimentParams.builder().status("concluded").build());
```

| Method | Endpoint | Notes |
|---|---|---|
| `listExperiments(params)` | `GET /api/v2/experiments` | Filters: `status`, `origin`, `kind`, `workloadId`, `q` (case-insensitive substring of the key or name; blank is ignored), `page`, `per` (max 100). Pagination is read from the `X-*` headers. List items have no `result`, `revisions` or per-arm `live`. |
| `getExperiment(id)` | `GET /api/v2/experiments/{id}` | Adds `result` (the last evaluation), `revisions` and each arm's `live` traffic. |
| `getExperimentByKey(key)` | `GET /api/v2/experiments/by_key/{key}` | Each `/`-separated part of the key is URL-encoded on its own (`a#b/c` → `a%23b/c`). A key with an empty, `.` or `..` part (`a/`, `a//b`, `a/../b`) can't be put in that path, so it throws `IllegalArgumentException` before sending; read it by id. |
| `registerExperiment(params)` | `POST /api/v2/experiments` | 2-10 arms, exactly one champion. Only the fields you set are sent. |
| `updateExperiment(id, params)` | `PATCH /api/v2/experiments/{id}` | `name`, `hypothesis`, `primaryMetric`, `evaluateAt`, or `status` `concluded`/`cancelled`. An ended test can't be reopened. Params that set no field throw `IllegalArgumentException` before sending, dry run included. |

Timestamps you pass (`evaluateAt`, `startedAt`) are an `Instant`, sent as ISO 8601 UTC, or an ISO
8601 string sent as is. Every read field of `Experiment` is a string as the server sent it
(`status`, `kind`, `origin`, `primaryMetric`, `verdict`, timestamps), `null` when absent, and
`raw()` holds the whole record.

Every method throws `CoolhandHttpException` with `status()` on a non-2xx response: `401` for a
missing, invalid or public key, `404` for an unknown id or key (or another client's), and `422`
(the message holds `{"errors": {field: [messages]}}`) for an invalid filter or body. Network
failures throw `CoolhandException`. `registerExperiment` and `updateExperiment` return
`Optional.empty()` on a dry run, without sending anything.

An arm registered without a template is scored on tagged logs: its `declared()` (from the
response) is the `DeclaredExperiment` to declare on its calls; see below.

### Live traffic per arm

On the detail view (`getExperiment`, `getExperimentByKey` with the private key, and what
`registerExperiment` and `updateExperiment` return) every arm has `live()`: its traffic so far,
counted from its logs the way the next score will count them. The list does not carry it, so
`live()` is `null` there.

```java
for (ExperimentArm arm : coolhand.getExperiment(id).arms()) {
    ExperimentArmLive live = arm.live();
    System.out.println(arm.key() + " " + live.calls() + " " + live.failures() + " "
            + live.cost().mean() + " " + live.latencyMs().mean() + " " + live.latencyMs().coverage());
}
```

`ExperimentArmLive` has `asOf` (when it was computed), `exposures` (what Squishling reported for the
arm: `null` unless the experiment comes from Squishling, `0` for registered but none received yet),
`firstExposureAt` and `latestExposureAt` (both nullable), `calls`, `failures`, and `cost` and
`latencyMs`, each an `ExperimentLiveStat` of `n`, `total`, `mean` and `coverage`. `n` counts
successful calls with a price or a latency; `total` and `mean` are `null` when there are none;
`coverage` is the share (0 to 1) of the arm's successful calls that carry the value, `null` when
there are no successful calls. A low `coverage` means the value is not being captured on every call.
`raw()` on `ExperimentArmLive` and `ExperimentLiveStat` holds the whole object, including any field
the server adds later. To list the logs behind an arm, pass its `declared()` key and arm to
`searchLogs` as `experimentKey` and `experimentArm`.

## The experiment service (ingest key)

`coolhand.experiments()` takes Squishling's experiment events as maps and sends them, unchanged,
to `POST /api/v2/experiment_events` with the key the client is configured with. The ingest key is
enough.

```java
// A registration has more fields than Map.of's 10 pairs, so build it with Map.ofEntries (or a LinkedHashMap).
coolhand.experiments().register(Map.ofEntries(Map.entry("type", "experiment.registered"),
        Map.entry("experiment_key", key), Map.entry("fingerprint", fp), ...));
coolhand.experiments().expose(Map.of("type", "experiment.exposure", "experiment_key", key, "arm", "challenger", ...));
coolhand.experiments().ended(Map.of("type", "experiment.ended", "experiment_key", key, "fingerprint", fp, "ended_at", ...));

coolhand.flush(Duration.ofSeconds(10)); // before the JVM exits, or use try-with-resources on the client
```

- Each method serializes the event on the calling thread, queues it and returns at once; **it
  never throws**. The event's `type` must match the method, or the event is dropped with a
  warning. An event that can't be serialized is dropped with a warning; changing the map
  afterwards changes nothing.
- `java.time`, `java.util.Date` and `Calendar` values anywhere in the event (nested maps and lists
  included) are sent as ISO 8601 strings: an `Instant`, `OffsetDateTime`, `ZonedDateTime`, `Date`
  or `Calendar` in UTC with milliseconds (`2026-12-02T00:00:00.000Z`, as coolhand-node sends a
  `Date`), any other (e.g. `LocalDate`) as its `toString()`. Strings are sent as they are. An event
  that contains itself (a cycle) or is nested more than 64 levels deep is dropped with a warning,
  as is one larger than the server's 128KB per-event limit once serialized. The server measures
  its own encoding, which escapes `<`, `>` and `&`, so an event just under the limit can still
  come back rejected (and is logged like any rejected event).
- A background thread sends the queue one request at a time, so events queued while a request is
  in flight go out together in the next: up to 500 per request, at most 50 of them registrations
  and endings (the rest wait for the next request, in order), and under the 10MB body limit.
- A network error, `429` or `5xx` is retried once after a second. The server dedupes exposures and
  endings and upserts registrations, so a resent batch is safe. Any other failure drops the batch
  and logs an error (whatever `silent` is, like a failed log submission).
- The server answers with one result per event; each `rejected` one is logged as a warning naming
  its type, experiment key and `call_id` or fingerprint, with the server's errors. The rest of the
  batch is unaffected.
- At most 10,000 events are held; past that, new ones are dropped, with one warning until the
  queue has drained.
- The sending thread is a daemon and does not keep the JVM alive. `coolhand.flush(Duration)` (and
  `close()`) waits for queued experiment events as well as captured logs; the service's own
  `flush(Duration)` waits for its events only.
- While Coolhand is unreachable each batch can take two request timeouts (`requestTimeout`, 30
  seconds by default) before it is dropped, and batches go one at a time, so a large backlog can
  take minutes to drain. Lower `requestTimeout` if that matters.

Rejected, oversized, unserializable and wrong-type events and the full-queue notice are logged at
`WARNING` unless `silent` (the default); a dropped batch is logged at `ERROR` always. The event
fields are in the API reference (`Report Experiment Events`).

### Should it still run?

```java
Optional<ExperimentStatusInfo> status = coolhand.experimentStatus("TicketTriage#call/haiku_is_enough");
boolean runChallenger = status
        .map(s -> s.status().equals("running")
                && s.revisions().stream()
                        .filter(r -> r.fingerprint().equals(fp))
                        .allMatch(r -> r.status().equals("running")))
        .orElse(false);
// runChallenger false: use the champion
```

Run the challenger only when the status is present and `running`, and so is the revision for your
challenger's fingerprint (`fp`): each fingerprint has its own status, so one revision can be
concluded or cancelled while the experiment keeps running. A fingerprint not listed yet (its
registration not yet processed) counts as running. An empty result means "fall back to the champion"
whatever the reason: it does not tell an unknown key (`404`) apart from an error or a timeout.

`experimentStatus(key)` reads `GET /api/v2/experiments/by_key/{key}` and returns `key`, `status`,
`startedAt`, `evaluateAt`, `endedAt` and `revisions`, where each revision (one per fingerprint) has
its own `status`. It works with either key; with the ingest key the server answers only for
experiments Squishling reported. It returns `Optional.empty()` for an unknown or unusable key, any
error, a timeout or an interrupt while waiting (the interrupt flag is set again), and never throws
(`experimentStatusAsync` never completes exceptionally, and each call gets its own future, so
cancelling or timing out yours doesn't affect other callers). It gives up after 5 seconds (or
`requestTimeout`, if lower) on the whole response, body included. An answer is cached per key for 60
seconds (the server's `Cache-Control: max-age`); a 404, timeout or other failure for 5 seconds.
Concurrent calls for one key share a request. A successful `registerExperiment` or
`updateExperiment` drops the cached answer for that experiment's key, so the next call reads it
again.

## Experiment tags on captured logs

Declare the arm a call ran under with `withContext`; every log captured inside is sent with
`declared.experiment = {key, arm, fingerprint}`, even with no workload or template declared.

```java
Message reply = Coolhand.withContext(
        DeclaredContext.builder()
                .experiment(DeclaredExperiment.of("TicketTriage#call/haiku_is_enough", "challenger")
                        .withFingerprint("3f9a1c2b4d5e"))
                .build(),
        () -> anthropic.messages().create(params));
```

See [declared-workloads.md](declared-workloads.md#experiment-tags) for the rules.
