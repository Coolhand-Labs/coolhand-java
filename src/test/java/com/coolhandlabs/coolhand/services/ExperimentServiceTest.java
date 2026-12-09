package com.coolhandlabs.coolhand.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.coolhandlabs.coolhand.CoolhandHttpException;
import com.coolhandlabs.coolhand.DeclaredExperiment;
import com.coolhandlabs.coolhand.model.Experiment;
import com.coolhandlabs.coolhand.model.ExperimentArm;
import com.coolhandlabs.coolhand.model.ExperimentArmLive;
import com.coolhandlabs.coolhand.model.ExperimentLiveStat;
import com.coolhandlabs.coolhand.model.ExperimentRevision;
import com.coolhandlabs.coolhand.model.ExperimentStatusInfo;
import com.coolhandlabs.coolhand.model.ListExperimentsParams;
import com.coolhandlabs.coolhand.model.Page;
import com.coolhandlabs.coolhand.model.RegisterExperimentArm;
import com.coolhandlabs.coolhand.model.RegisterExperimentParams;
import com.coolhandlabs.coolhand.model.UpdateExperimentParams;
import com.coolhandlabs.coolhand.support.FakeServer;
import com.coolhandlabs.coolhand.support.LogCapture;
import com.coolhandlabs.coolhand.support.RecordingHttpClient;
import com.coolhandlabs.coolhand.support.TestSupport;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ExperimentServiceTest {
    private static final String SUMMARY = "{\"id\":\"exp_1\",\"key\":\"checkout-copy\",\"name\":\"Shorter copy\","
            + "\"hypothesis\":null,\"kind\":\"custom\",\"origin\":\"api\",\"status\":\"running\","
            + "\"primary_metric\":\"feedback\",\"workload_id\":null,\"started_at\":\"2026-12-01T00:00:00Z\","
            + "\"evaluate_at\":\"2026-12-21T00:00:00Z\",\"ended_at\":null,\"evaluated_at\":null,\"verdict\":null,"
            + "\"recommended_arm_key\":null,\"arms\":[{\"key\":\"control\",\"name\":\"Control\",\"role\":\"champion\","
            + "\"arm_type\":\"template\",\"template_id\":\"tpl_1\",\"declared\":null},{\"key\":\"short\",\"name\":\"short\","
            + "\"role\":\"challenger\",\"arm_type\":\"metadata_tag\",\"template_id\":null,"
            + "\"declared\":{\"experiment\":{\"key\":\"checkout-copy\",\"arm\":\"short\"}}}]";
    private static final String LIVE = "{\"as_of\":\"2026-12-09T14:02:31Z\",\"exposures\":120,"
            + "\"first_exposure_at\":\"2026-12-01T09:20:00Z\",\"latest_exposure_at\":\"2026-12-09T13:59:12Z\","
            + "\"calls\":118,\"failures\":3,\"cost\":{\"n\":112,\"total\":0.4704,\"mean\":0.0042,\"coverage\":0.9739},"
            + "\"latency_ms\":{\"n\":115,\"total\":212750,\"mean\":1850,\"coverage\":1}}";
    private static final String EMPTY_LIVE = "{\"as_of\":\"2026-12-09T14:02:31Z\",\"exposures\":null,"
            + "\"first_exposure_at\":null,\"latest_exposure_at\":null,\"calls\":0,\"failures\":0,"
            + "\"cost\":{\"n\":0,\"total\":null,\"mean\":null,\"coverage\":null},"
            + "\"latency_ms\":{\"n\":0,\"total\":null,\"mean\":null,\"coverage\":null}}";
    private static final String DETAIL = SUMMARY + ",\"result\":{\"window\":{},\"metrics\":{}},\"revisions\":[]}";

    // The detail view's arms carry `live`; SUMMARY's, like the list's, do not.
    private static String detailWithLive(String controlLive, String shortLive) {
        return DETAIL.replace("\"declared\":null}", "\"declared\":null,\"live\":" + controlLive + "}")
                .replace("\"arm\":\"short\"}}}", "\"arm\":\"short\"}},\"live\":" + shortLive + "}");
    }

    private static final String STATUS = "{\"key\":\"TicketTriage#call/haiku\",\"status\":\"running\","
            + "\"started_at\":\"2026-12-01T00:00:00Z\",\"evaluate_at\":\"2026-12-08T00:00:00Z\",\"ended_at\":null,"
            + "\"revisions\":[{\"fingerprint\":\"3f9a\",\"status\":\"concluded\",\"traffic_percent\":20.0,"
            + "\"registered_at\":\"2026-12-01T00:00:01Z\",\"ended_at\":\"2026-12-02T00:00:00Z\"}]}";

    private final FakeServer api = new FakeServer();

    @AfterEach
    void close() {
        api.close();
    }

    private ServiceConfig.Builder config() {
        return ServiceConfig.builder().apiKey(TestSupport.API_KEY).baseUrl(api.baseUrl());
    }

    private ExperimentService service() {
        return new ExperimentService(config().build());
    }

    @Test
    void targetsTheExperimentsEndpoint() {
        assertEquals(api.baseUrl() + "/api/v2/experiments", service().getApiEndpoint());
    }

    @Test
    void listSendsTheFiltersWithThePrivateKeyAndReadsPaginationFromTheHeaders() {
        api.on("/api/v2/experiments", FakeServer.json(200, "[" + SUMMARY + "}]",
                Map.of("X-Page", "2", "X-Per-Page", "10", "X-Total-Count", "11", "X-Total-Pages", "2")));
        Page<Experiment> page = service().listExperiments(ListExperimentsParams.builder().status("running")
                .origin("squishling").kind("model").workloadId("wkl_1").page(2).per(10).build());

        FakeServer.Received r = api.take();
        assertEquals("/api/v2/experiments?status=running&origin=squishling&kind=model&workload_id=wkl_1&page=2&per=10",
                r.target());
        assertEquals(TestSupport.API_KEY, r.header("X-API-Key"));
        assertEquals(2, page.pagination().currentPage());
        assertEquals(11, page.pagination().totalCount());
        assertFalse(page.pagination().hasNextPage());

        Experiment e = page.items().get(0);
        assertEquals("exp_1", e.id());
        assertEquals("feedback", e.primaryMetric());
        assertNull(e.hypothesis());
        assertNull(e.result());
        assertEquals(List.of(), e.revisions());
        assertEquals("tpl_1", e.arms().get(0).templateId());
        assertNull(e.arms().get(0).declared());
        assertEquals(DeclaredExperiment.of("checkout-copy", "short"), e.arms().get(1).declared());
        assertEquals("metadata_tag", e.arms().get(1).armType());
    }

    @Test
    void listSendsNoQueryWithoutParams() {
        api.on("/api/v2/experiments", FakeServer.json(200, "[]"));
        service().listExperiments(null);
        assertEquals("/api/v2/experiments", api.take().target());
    }

    @Test
    void listThrowsWithTheStatusForAnUnknownFilter() {
        api.on("/api/v2/experiments", FakeServer.json(422, "{\"errors\":{\"status\":[\"is not included in the list\"]}}"));
        CoolhandHttpException e = assertThrows(CoolhandHttpException.class,
                () -> service().listExperiments(ListExperimentsParams.builder().status("paused").build()));
        assertEquals(422, e.status());
    }

    @Test
    void getReadsTheDetailByHashid() {
        api.on("/api/v2/experiments/", FakeServer.json(200, DETAIL));
        Experiment e = service().getExperiment("exp_1");
        assertEquals("/api/v2/experiments/exp_1", api.take().target());
        assertTrue(e.result().has("metrics"));
        assertEquals("exp_1", e.raw().get("id").asText());

        api.on("/api/v2/experiments/", FakeServer.json(404, "{\"errors\":{}}"));
        assertEquals(404, assertThrows(CoolhandHttpException.class, () -> service().getExperiment("other")).status());
        assertThrows(IllegalArgumentException.class, () -> service().getExperiment(" "));
        assertThrows(IllegalArgumentException.class, () -> service().getExperiment(".."));
    }

    @Test
    void getReadsASquishlingExperimentsRevisions() {
        String detail = SUMMARY.replace("\"origin\":\"api\"", "\"origin\":\"squishling\"")
                + ",\"result\":null,\"revisions\":[{\"fingerprint\":\"3f9a\",\"status\":\"concluded\","
                + "\"traffic_percent\":20.0,\"registered_at\":\"2026-12-01T00:00:01Z\",\"ended_at\":\"2026-12-02T00:00:00Z\"},"
                + "{\"fingerprint\":\"7c1d\",\"status\":\"running\",\"traffic_percent\":null,\"registered_at\":null,"
                + "\"ended_at\":null}]}";
        api.on("/api/v2/experiments/", FakeServer.json(200, detail));
        Experiment e = service().getExperiment("exp_1");
        assertEquals("squishling", e.origin());
        assertEquals(List.of(
                new ExperimentRevision("3f9a", "concluded", 20.0, "2026-12-01T00:00:01Z", "2026-12-02T00:00:00Z"),
                new ExperimentRevision("7c1d", "running", null, null, null)), e.revisions());
    }

    @Test
    void getByKeyEncodesEachSegmentAndKeepsTheSlashes() {
        api.on("/api/v2/experiments/by_key/", FakeServer.json(200, DETAIL));
        service().getExperimentByKey("TicketTriage#call/x?");
        assertEquals("/api/v2/experiments/by_key/TicketTriage%23call/x%3F", api.take().path());

        for (String key : new String[] {"a/", "a//b", "a/../b", "./a", "", " "}) {
            assertThrows(IllegalArgumentException.class, () -> service().getExperimentByKey(key), key);
        }
        assertThrows(IllegalArgumentException.class, () -> service().getExperimentByKey(null));
        assertNull(api.poll(Duration.ofMillis(100)));
    }

    @Test
    void registerPostsOnlyTheGivenFieldsWithInstantsAsIso8601() {
        api.on("/api/v2/experiments", FakeServer.json(201, DETAIL));
        Experiment e = service().registerExperiment(RegisterExperimentParams.builder()
                .key("checkout-copy").name("Shorter copy").hypothesis("Shorter is better").primaryMetric("feedback")
                .kind("prompt").workloadId("wl_8x2")
                .evaluateAt(Instant.parse("2026-12-21T00:00:00Z")).startedAt("2026-12-01T00:00:00Z")
                .arms(RegisterExperimentArm.champion("control").withTemplateId("tpl_1"),
                        RegisterExperimentArm.challenger("short").withName("Short"),
                        RegisterExperimentArm.challenger("long").withTemplateExternalKey("Checkout#copy/long"))
                .build()).orElseThrow();

        FakeServer.Received r = api.take();
        assertEquals("POST", r.method());
        assertEquals("/api/v2/experiments", r.path());
        assertEquals("application/json", r.header("Content-Type"));
        assertEquals(TestSupport.json("{\"experiment\":{\"key\":\"checkout-copy\",\"name\":\"Shorter copy\","
                + "\"hypothesis\":\"Shorter is better\",\"kind\":\"prompt\",\"primary_metric\":\"feedback\","
                + "\"started_at\":\"2026-12-01T00:00:00Z\",\"evaluate_at\":\"2026-12-21T00:00:00.000Z\","
                + "\"workload_id\":\"wl_8x2\","
                + "\"arms\":[{\"key\":\"control\",\"role\":\"champion\",\"template_id\":\"tpl_1\"},"
                + "{\"key\":\"short\",\"role\":\"challenger\",\"name\":\"Short\"},"
                + "{\"key\":\"long\",\"role\":\"challenger\",\"template_external_key\":\"Checkout#copy/long\"}]}}"), r.json());
        assertEquals("checkout-copy", e.key());
    }

    @Test
    void registerThrowsWithTheFieldErrorsOnA422() {
        api.on("/api/v2/experiments", FakeServer.json(422, "{\"errors\":{\"arms\":[\"needs exactly one champion\"]}}"));
        CoolhandHttpException e = assertThrows(CoolhandHttpException.class,
                () -> service().registerExperiment(RegisterExperimentParams.builder().key("k").name("n")
                        .evaluateAt("2026-12-21T00:00:00Z").arms(RegisterExperimentArm.challenger("a")).build()));
        assertEquals(422, e.status());
        assertTrue(e.getMessage().contains("needs exactly one champion"));
    }

    @Test
    void registerRejectsBadArgumentsBeforeSending() {
        assertThrows(IllegalArgumentException.class, () -> service().registerExperiment(null));
        assertThrows(IllegalArgumentException.class, () -> new RegisterExperimentParams("k", "n", 42, List.of(),
                null, null, null, null, null));
        RegisterExperimentArm champion = RegisterExperimentArm.champion("control");
        for (org.junit.jupiter.api.function.Executable nullArm : List.<org.junit.jupiter.api.function.Executable>of(
                () -> RegisterExperimentParams.builder().arms(champion, null).build(),
                () -> RegisterExperimentParams.builder().arms(java.util.Arrays.asList(champion, null)).build())) {
            assertEquals("registerExperiment: arms must not contain null",
                    assertThrows(IllegalArgumentException.class, nullArm).getMessage());
        }
        assertNull(RegisterExperimentParams.builder().arms((RegisterExperimentArm[]) null).build().arms());
        assertNull(api.poll(Duration.ofMillis(100)));
    }

    @Test
    void registerAndUpdateSendNothingOnADryRun() {
        ExperimentService dry = new ExperimentService(config().dryRun(true).build());
        assertTrue(dry.registerExperiment(RegisterExperimentParams.builder().key("k").build()).isEmpty());
        assertTrue(dry.updateExperiment("exp_1", UpdateExperimentParams.builder().status("cancelled").build()).isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> dry.updateExperiment(" ", UpdateExperimentParams.builder().status("cancelled").build()));
        assertNull(api.poll(Duration.ofMillis(100)));
    }

    @Test
    void updateRejectsParamsThatSetNoFieldBeforeSendingEvenOnADryRun() {
        ExperimentService dry = new ExperimentService(config().dryRun(true).build());
        for (ExperimentService s : List.of(dry, service())) {
            assertEquals("updateExperiment: params must set at least one field", assertThrows(IllegalArgumentException.class,
                    () -> s.updateExperiment("exp_1", UpdateExperimentParams.builder().build())).getMessage());
        }
        assertNull(api.poll(Duration.ofMillis(100)));
    }

    @Test
    void updatePatchesOnlyTheGivenFields() {
        api.on("/api/v2/experiments/", FakeServer.json(200, DETAIL));
        service().updateExperiment("exp_1", UpdateExperimentParams.builder().status("concluded")
                .evaluateAt(Instant.parse("2026-12-30T00:00:00Z")).build());
        FakeServer.Received r = api.take();
        assertEquals("PATCH", r.method());
        assertEquals("/api/v2/experiments/exp_1", r.path());
        assertEquals(TestSupport.json("{\"experiment\":{\"evaluate_at\":\"2026-12-30T00:00:00.000Z\",\"status\":\"concluded\"}}"),
                r.json());

        api.on("/api/v2/experiments/", FakeServer.json(422, "{\"errors\":{\"status\":[\"can't be reopened\"]}}"));
        assertEquals(422, assertThrows(CoolhandHttpException.class,
                () -> service().updateExperiment("exp_1", UpdateExperimentParams.builder().status("running").build())).status());
    }

    @Test
    void experimentAndStatusRecordsReadNullListsAsEmptyAndRejectNullElementsWithAMessage() {
        Experiment noLists = new Experiment("exp_1", "k", "n", null, null, null, "running", null, null, null, null, null,
                null, null, null, null, null, null, null);
        assertEquals(List.of(), noLists.arms());
        assertEquals(List.of(), noLists.revisions());
        assertEquals(List.of(), new ExperimentStatusInfo("k", "running", "s", "e", null, null).revisions());

        ExperimentArm arm = Experiment.fromJson(TestSupport.json(DETAIL)).arms().get(0);
        ExperimentRevision revision = new ExperimentRevision("3f9a", "running", null, null, null);
        assertEquals("Experiment: arms must not contain null", assertThrows(IllegalArgumentException.class,
                () -> new Experiment("exp_1", "k", "n", null, null, null, "running", null, null, null, null, null, null,
                        null, null, Arrays.asList(arm, null), null, List.of(), null)).getMessage());
        assertEquals("Experiment: revisions must not contain null", assertThrows(IllegalArgumentException.class,
                () -> new Experiment("exp_1", "k", "n", null, null, null, "running", null, null, null, null, null, null,
                        null, null, List.of(arm), null, Arrays.asList(revision, null), null)).getMessage());
        assertEquals("ExperimentStatusInfo: revisions must not contain null", assertThrows(IllegalArgumentException.class,
                () -> new ExperimentStatusInfo("k", "running", "s", "e", null, Arrays.asList(null, revision))).getMessage());
    }

    // ------------------------------------------------------------------ experimentStatus

    @Test
    void statusReadsTheIngestKeyBodyByKey() {
        api.on("/api/v2/experiments/by_key/", FakeServer.json(200, STATUS));
        ExperimentStatusInfo status = service().experimentStatus("TicketTriage#call/haiku").orElseThrow();
        assertEquals("/api/v2/experiments/by_key/TicketTriage%23call/haiku", api.take().path());
        assertEquals("running", status.status());
        assertNull(status.endedAt());
        assertEquals(List.of(new ExperimentRevision("3f9a", "concluded", 20.0, "2026-12-01T00:00:01Z",
                "2026-12-02T00:00:00Z")), status.revisions());
    }

    @Test
    void statusProjectsAPrivateKeyDetailBodyOntoTheSameFields() {
        api.on("/api/v2/experiments/by_key/", FakeServer.json(200, DETAIL));
        assertEquals(new ExperimentStatusInfo("checkout-copy", "running", "2026-12-01T00:00:00Z", "2026-12-21T00:00:00Z",
                null, List.of()), service().experimentStatus("checkout-copy").orElseThrow());
    }

    @Test
    void statusIsEmptyWithoutWarningOnA404() {
        api.on("/api/v2/experiments/by_key/", FakeServer.json(404, "{\"errors\":{}}"));
        try (LogCapture logs = new LogCapture()) {
            assertTrue(new ExperimentService(config().silent(false).build()).experimentStatus("unknown").isEmpty());
            assertEquals(List.of(), logs.warningsContaining("experimentStatus"));
        }
    }

    @Test
    void statusIsEmptyAndWarnsOnAServerErrorANetworkErrorOrABadBody() {
        try (LogCapture logs = new LogCapture()) {
            api.on("/api/v2/experiments/by_key/", FakeServer.json(500, "{}"));
            assertTrue(new ExperimentService(config().silent(false).build()).experimentStatus("a").isEmpty());
            api.on("/api/v2/experiments/by_key/", FakeServer.json(200, "{\"key\":\"b\",\"status\":\"paused\"}"));
            assertTrue(new ExperimentService(config().silent(false).build()).experimentStatus("b").isEmpty());
            ExperimentService unreachable = new ExperimentService(config().silent(false).baseUrl("http://127.0.0.1:1").build());
            assertTrue(unreachable.experimentStatus("c").isEmpty());
            assertEquals(3, logs.warningsContaining("experimentStatus").size(), logs.warnings().toString());
            assertTrue(logs.warnings().stream().noneMatch(w -> w.contains(TestSupport.API_KEY)));
        }
    }

    @Test
    void statusIsEmptyAndWarnsWhenOneRevisionHasAnUnknownStatus() {
        String body = STATUS.replace("]}", ",{\"fingerprint\":\"7c1d\",\"status\":\"paused\",\"traffic_percent\":20.0,"
                + "\"registered_at\":\"2026-12-02T00:00:01Z\",\"ended_at\":null}]}");
        api.on("/api/v2/experiments/by_key/", FakeServer.json(200, body));
        try (LogCapture logs = new LogCapture()) {
            assertTrue(new ExperimentService(config().silent(false).build()).experimentStatus("k").isEmpty());
            assertEquals(1, logs.warningsContaining("experimentStatus").size(), logs.warnings().toString());
        }
    }

    @Test
    void statusGivesUpAfterTheRequestTimeoutWhenLowerThanFiveSeconds() {
        CountDownLatch release = new CountDownLatch(1);
        api.on("/api/v2/experiments/by_key/", (req, ex) -> {
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            FakeServer.json(200, STATUS).respond(req, ex);
        });
        ExperimentService s = new ExperimentService(config().requestTimeout(Duration.ofMillis(200)).build());
        long start = System.nanoTime();
        assertTrue(s.experimentStatus("slow").isEmpty());
        assertTrue(Duration.ofNanos(System.nanoTime() - start).compareTo(Duration.ofSeconds(3)) < 0);
        release.countDown();
    }

    @Test
    void statusGivesUpWhenTheBodyStallsAfterTheHeadersAndCachesTheFailure() throws InterruptedException {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch clientGone = new CountDownLatch(1);
        api.on("/api/v2/experiments/by_key/", FakeServer.stalledBody(200, STATUS, release, clientGone));
        try (LogCapture logs = new LogCapture()) {
            ExperimentService s = new ExperimentService(config().silent(false).requestTimeout(Duration.ofMillis(200)).build());
            long start = System.nanoTime();
            assertTrue(s.experimentStatus("stalled").isEmpty());
            assertTrue(Duration.ofNanos(System.nanoTime() - start).compareTo(Duration.ofSeconds(3)) < 0);
            api.take();
            assertTrue(s.experimentStatus("stalled").isEmpty());
            assertNull(api.poll(Duration.ofMillis(100)));
            assertEquals(1, logs.warningsContaining("no complete response within 200 ms").size(), logs.warnings().toString());
            assertTrue(clientGone.await(5, TimeUnit.SECONDS), "the stalled request's connection was closed");
        } finally {
            release.countDown();
        }
    }

    @Test
    void statusRequestTimeoutIsTheLowerOfFiveSecondsAndTheRequestTimeout() {
        api.on("/api/v2/experiments/by_key/", FakeServer.json(200, STATUS));
        Map<Duration, Duration> expected = new java.util.LinkedHashMap<>();
        expected.put(Duration.ofMillis(200), Duration.ofMillis(200));
        expected.put(Duration.ofSeconds(10), Duration.ofSeconds(5));
        expected.put(Duration.ofSeconds(30), Duration.ofSeconds(5));
        expected.forEach((requestTimeout, statusTimeout) -> {
            RecordingHttpClient http = new RecordingHttpClient();
            ExperimentService s = new ExperimentService(config().requestTimeout(requestTimeout).httpClient(http).build());
            assertTrue(s.experimentStatus("k").isPresent());
            assertEquals(Optional.of(statusTimeout), http.requests().get(0).timeout(), "requestTimeout " + requestTimeout);
            s.getExperimentByKey("k");
            assertEquals(Optional.of(requestTimeout), http.requests().get(1).timeout(), "requestTimeout " + requestTimeout);
        });
    }

    @Test
    void statusIsEmptyForAnUnusableKeyWithoutSending() {
        try (LogCapture logs = new LogCapture()) {
            ExperimentService s = new ExperimentService(config().silent(false).build());
            assertTrue(s.experimentStatus("a//b").isEmpty());
            assertTrue(s.experimentStatus(null).isEmpty());
            assertNull(api.poll(Duration.ofMillis(100)));
            assertTrue(logs.warnings().contains("[coolhand-java] ⚠️ experimentStatus: key must be a non-empty string"),
                    logs.warnings().toString());
            assertEquals(List.of(), logs.warningsContaining("experimentStatus(\"null\")"));
        }
    }

    @Test
    void statusCachesAnAnswerFor60SecondsAndAFailureFor5AndSharesARequestInFlight() {
        AtomicLong now = new AtomicLong();
        ExperimentService s = new ExperimentService(config().build(), now::get);
        api.on("/api/v2/experiments/by_key/", FakeServer.json(200, STATUS));

        CompletableFuture<Optional<ExperimentStatusInfo>> first = s.experimentStatusAsync("k");
        CompletableFuture<Optional<ExperimentStatusInfo>> second = s.experimentStatusAsync("k");
        assertTrue(first.join().isPresent());
        assertTrue(second.join().isPresent());
        api.take();
        assertNull(api.poll(Duration.ofMillis(100)));
        now.addAndGet(Duration.ofSeconds(59).toNanos());
        assertTrue(s.experimentStatus("k").isPresent());
        assertNull(api.poll(Duration.ofMillis(100)));
        now.addAndGet(Duration.ofSeconds(2).toNanos());
        assertTrue(s.experimentStatus("k").isPresent());
        api.take();

        api.on("/api/v2/experiments/by_key/", FakeServer.json(404, "{}"));
        assertTrue(s.experimentStatus("missing").isEmpty());
        api.take();
        now.addAndGet(Duration.ofSeconds(4).toNanos());
        assertTrue(s.experimentStatus("missing").isEmpty());
        assertNull(api.poll(Duration.ofMillis(100)));
        now.addAndGet(Duration.ofSeconds(2).toNanos());
        assertTrue(s.experimentStatus("missing").isEmpty());
        api.take();
    }

    @Test
    void aStatusCacheMissPrunesExpiredEntriesAndAHitLeavesTheCacheAlone() {
        AtomicLong now = new AtomicLong();
        ExperimentService s = new ExperimentService(config().build(), now::get);
        api.on("/api/v2/experiments/by_key/", FakeServer.json(200, STATUS));

        assertTrue(s.experimentStatus("a").isPresent());
        assertTrue(s.experimentStatus("b").isPresent());
        assertEquals(2, s.cachedStatusCount());

        now.addAndGet(Duration.ofSeconds(61).toNanos());
        assertTrue(s.experimentStatus("a").isPresent());
        assertEquals(1, s.cachedStatusCount(), "the miss on a pruned the expired b");

        now.addAndGet(Duration.ofSeconds(39).toNanos()); // a has 21s left
        assertTrue(s.experimentStatus("c").isPresent());
        assertEquals(2, s.cachedStatusCount());
        now.addAndGet(Duration.ofSeconds(30).toNanos()); // a expired, c still live
        assertTrue(s.experimentStatus("c").isPresent());
        assertEquals(2, s.cachedStatusCount(), "a hit on c does not prune the expired a");
        assertEquals(4, drainRequests());
    }

    private int drainRequests() {
        int count = 0;
        while (api.poll(Duration.ofMillis(100)) != null) {
            count++;
        }
        return count;
    }

    /** Holds every status request until released. */
    private CountDownLatch blockStatus() {
        CountDownLatch release = new CountDownLatch(1);
        api.on("/api/v2/experiments/by_key/", (req, ex) -> {
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            FakeServer.json(200, STATUS).respond(req, ex);
        });
        return release;
    }

    @Test
    void aCallerCancellingTimingOutOrCompletingItsFutureLeavesTheSharedRequestAlone() {
        CountDownLatch release = blockStatus();
        ExperimentService s = service();

        CompletableFuture<Optional<ExperimentStatusInfo>> cancelled = s.experimentStatusAsync("k");
        assertTrue(cancelled.cancel(true));
        CompletableFuture<Optional<ExperimentStatusInfo>> timedOut = s.experimentStatusAsync("k").orTimeout(10, TimeUnit.MILLISECONDS);
        assertThrows(java.util.concurrent.CompletionException.class, timedOut::join);
        assertTrue(s.experimentStatusAsync("k").complete(Optional.empty()));

        CompletableFuture<Optional<ExperimentStatusInfo>> waiting = s.experimentStatusAsync("k");
        assertFalse(waiting.isDone());
        release.countDown();
        assertEquals("running", waiting.join().orElseThrow().status());
        assertEquals("running", s.experimentStatus("k").orElseThrow().status());
        api.take();
        assertNull(api.poll(Duration.ofMillis(100)));
    }

    @Test
    void registerAndUpdateDropTheCachedStatusForTheirKeyOnly() {
        String concluded = DETAIL.replace("\"status\":\"running\"", "\"status\":\"concluded\"");
        api.on("/api/v2/experiments/by_key/", FakeServer.json(200, DETAIL));
        ExperimentService s = service();
        assertEquals("running", s.experimentStatus("checkout-copy").orElseThrow().status());
        assertTrue(s.experimentStatus("another-test").isPresent());

        api.on("/api/v2/experiments/", FakeServer.json(200, concluded));
        api.on("/api/v2/experiments/by_key/", FakeServer.json(200, concluded));
        s.updateExperiment("exp_1", UpdateExperimentParams.builder().status("concluded").build());
        assertEquals("concluded", s.experimentStatus("checkout-copy").orElseThrow().status());

        api.on("/api/v2/experiments", FakeServer.json(201, DETAIL));
        api.on("/api/v2/experiments/by_key/", FakeServer.json(200, DETAIL));
        s.registerExperiment(RegisterExperimentParams.builder().key("checkout-copy").name("n")
                .evaluateAt("2026-12-21T00:00:00Z").build());
        assertEquals("running", s.experimentStatus("checkout-copy").orElseThrow().status());

        api.on("/api/v2/experiments/", FakeServer.json(200, "{\"id\":\"exp_1\",\"status\":\"concluded\"}"));
        s.updateExperiment("exp_1", UpdateExperimentParams.builder().status("concluded").build());
        assertEquals("running", s.experimentStatus("checkout-copy").orElseThrow().status());
        assertTrue(s.experimentStatus("another-test").isPresent());

        assertEquals(List.of("GET", "GET", "PATCH", "GET", "POST", "GET", "PATCH"),
                api.drain().stream().map(FakeServer.Received::method).toList());
    }

    @Test
    void statusReturnsEmptyWithoutThrowingWhenInterruptedAndKeepsTheInterrupt() {
        CountDownLatch release = blockStatus();
        ExperimentService s = service();
        Thread.currentThread().interrupt();
        try {
            assertTrue(s.experimentStatus("k").isEmpty());
        } finally {
            assertTrue(Thread.interrupted());
        }
        release.countDown();
        assertTrue(s.experimentStatus("k").isPresent());
        api.take();
        assertNull(api.poll(Duration.ofMillis(100)));
    }

    @Test
    void listSendsQAlongsideTheOtherFilters() {
        api.on("/api/v2/experiments", FakeServer.json(200, "[]"));
        service().listExperiments(ListExperimentsParams.builder().q("haiku & co").status("running").build());
        assertEquals("/api/v2/experiments?status=running&q=haiku+%26+co", api.take().target());
    }

    @Test
    void listLeavesLiveOffTheArms() {
        api.on("/api/v2/experiments", FakeServer.json(200, "[" + SUMMARY + "}]"));
        Experiment e = service().listExperiments(null).items().get(0);
        assertEquals(2, e.arms().size());
        e.arms().forEach(arm -> assertNull(arm.live()));
    }

    @Test
    void getReadsEachArmsLiveTraffic() {
        api.on("/api/v2/experiments/", FakeServer.json(200, detailWithLive(LIVE, EMPTY_LIVE)));
        List<ExperimentArm> arms = service().getExperiment("exp_1").arms();

        ExperimentArmLive live = arms.get(0).live();
        assertEquals("2026-12-09T14:02:31Z", live.asOf());
        assertEquals(120L, live.exposures());
        assertEquals("2026-12-01T09:20:00Z", live.firstExposureAt());
        assertEquals("2026-12-09T13:59:12Z", live.latestExposureAt());
        assertEquals(118, live.calls());
        assertEquals(3, live.failures());
        assertEquals(112, live.cost().n());
        assertEquals(0.4704, live.cost().total());
        assertEquals(0.0042, live.cost().mean());
        assertEquals(0.9739, live.cost().coverage());
        assertEquals(115, live.latencyMs().n());
        assertEquals(212750.0, live.latencyMs().total());
        assertEquals(1850.0, live.latencyMs().mean());
        assertEquals(1.0, live.latencyMs().coverage());
    }

    @Test
    void keepsTheNullableLiveFieldsAsNull() {
        api.on("/api/v2/experiments/", FakeServer.json(200, detailWithLive(LIVE, EMPTY_LIVE)));
        ExperimentArmLive live = service().getExperiment("exp_1").arms().get(1).live();
        assertNull(live.exposures());
        assertNull(live.firstExposureAt());
        assertNull(live.latestExposureAt());
        assertEquals(0, live.calls());
        for (ExperimentLiveStat stat : List.of(live.cost(), live.latencyMs())) {
            assertEquals(0, stat.n());
            assertNull(stat.total());
            assertNull(stat.mean());
            assertNull(stat.coverage());
        }
    }

    @Test
    void treatsALiveThatIsNullOrNotAnObjectAsAbsent() {
        api.on("/api/v2/experiments/", FakeServer.json(200, detailWithLive("null", "\"n/a\"")));
        List<ExperimentArm> arms = service().getExperiment("exp_1").arms();
        assertNull(arms.get(0).live());
        assertNull(arms.get(1).live());
    }

    @Test
    void keepsZeroExposuresDistinctFromNull() {
        String zero = LIVE.replace("\"exposures\":120", "\"exposures\":0");
        api.on("/api/v2/experiments/", FakeServer.json(200, detailWithLive(zero, EMPTY_LIVE)));
        assertEquals(0L, service().getExperiment("exp_1").arms().get(0).live().exposures());
    }

    @Test
    void keepsFieldsTheDefinitionDoesNotDeclareInRaw() {
        String extended = LIVE.replace("\"calls\":118", "\"p95_ms\":4100,\"calls\":118")
                .replace("\"cost\":{", "\"cost\":{\"currency\":\"USD\",");
        api.on("/api/v2/experiments/", FakeServer.json(200, detailWithLive(extended, EMPTY_LIVE)));
        ExperimentArmLive live = service().getExperiment("exp_1").arms().get(0).live();
        assertEquals(4100, live.raw().get("p95_ms").asInt());
        assertEquals("USD", live.cost().raw().get("currency").asText());
    }

    @Test
    void liveIsOnEveryDetailShapedResponse() {
        String detail = detailWithLive(LIVE, EMPTY_LIVE);
        api.on("/api/v2/experiments/by_key/", FakeServer.json(200, detail));
        assertEquals(118, service().getExperimentByKey("checkout-copy").arms().get(0).live().calls());

        api.on("/api/v2/experiments", FakeServer.json(201, detail));
        assertEquals(118, service().registerExperiment(RegisterExperimentParams.builder().key("k").name("n")
                .arms(RegisterExperimentArm.champion("control"), RegisterExperimentArm.challenger("short")).build())
                .orElseThrow().arms().get(0).live().calls());

        api.on("/api/v2/experiments/", FakeServer.json(200, detail));
        assertEquals(118, service().updateExperiment("exp_1", UpdateExperimentParams.builder().name("n2").build())
                .orElseThrow().arms().get(0).live().calls());
    }
}
