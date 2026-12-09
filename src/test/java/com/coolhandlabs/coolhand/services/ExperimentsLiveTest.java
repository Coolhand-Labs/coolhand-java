package com.coolhandlabs.coolhand.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.coolhandlabs.coolhand.CallData;
import com.coolhandlabs.coolhand.CollectionMethod;
import com.coolhandlabs.coolhand.Coolhand;
import com.coolhandlabs.coolhand.CoolhandHttpException;
import com.coolhandlabs.coolhand.DeclaredContext;
import com.coolhandlabs.coolhand.DeclaredExperiment;
import com.coolhandlabs.coolhand.LogResponse;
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
import com.coolhandlabs.coolhand.model.SearchLogsParams;
import com.coolhandlabs.coolhand.model.UpdateExperimentParams;
import com.coolhandlabs.coolhand.support.LogCapture;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The experiments API against a real Coolhand server; nothing is mocked. Tagged {@code live}, which
 * {@code mvn -B verify} excludes; run it with {@code mvn -B test -Plive}. Even then it skips itself
 * unless {@code COOLHAND_LIVE_BASE_URL} is set. The ingest-key tests (experiment service, status read,
 * experiment tags on logs) also need {@code COOLHAND_LIVE_INGEST_KEY}, the private-key tests
 * {@code COOLHAND_LIVE_API_KEY}. Keys come from the environment only. Every run uses fresh keys.
 */
@Tag("live")
class ExperimentsLiveTest {
    private static final String BASE_URL = System.getenv("COOLHAND_LIVE_BASE_URL");
    private static final String INGEST_KEY = System.getenv("COOLHAND_LIVE_INGEST_KEY");
    private static final String PRIVATE_KEY = System.getenv("COOLHAND_LIVE_API_KEY");
    private static final Duration WAIT = Duration.ofSeconds(30);
    private static final SecureRandom RANDOM = new SecureRandom();

    private static String hex(int bytes) {
        byte[] b = new byte[bytes];
        RANDOM.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    private static String freshKey() {
        return "JavaLive#call/run_" + System.currentTimeMillis() + "_" + hex(3);
    }

    private static ServiceConfig config(String apiKey) {
        return ServiceConfig.builder().apiKey(apiKey).silent(false).baseUrl(BASE_URL).build();
    }

    private static Map<String, Object> registration(String key, String fingerprint) {
        return Map.of(
                "type", "experiment.registered",
                "experiment_key", key,
                "name", "java live",
                "fingerprint", fingerprint,
                "hypothesis", Map.of("text", "The challenger is as good for less", "lowers", List.of("cost")),
                "window", Map.of("ends_at", Instant.now().plus(Duration.ofDays(7)).toString()),
                "unit", Map.of("kind", "call"),
                "traffic_percent", 20,
                "challenger", Map.of("changed", List.of("model"), "settings", Map.of("model", "claude-haiku-4-5")),
                "sent_at", Instant.now()); // a java.time value, sent as an ISO 8601 string
    }

    private static Map<String, Object> exposure(String key, String fingerprint, String arm, int unitBucket) {
        return Map.of(
                "type", "experiment.exposure",
                "experiment_key", key,
                "fingerprint", fingerprint,
                "arm", arm,
                "unit_bucket", unitBucket,
                "traffic_percent", 20,
                "call_id", "call-" + hex(6),
                "occurred_at", Instant.now().toString(),
                "facts", Map.of("squished", true, "latency_ms", 812));
    }

    @Nested
    class WithTheIngestKey {
        private ExperimentEventService events() {
            assumeTrue(BASE_URL != null && INGEST_KEY != null, "COOLHAND_LIVE_BASE_URL and COOLHAND_LIVE_INGEST_KEY not set");
            return new ExperimentEventService(config(INGEST_KEY));
        }

        private ExperimentService experiments() {
            return new ExperimentService(config(INGEST_KEY));
        }

        @Test
        void registersThroughTheExperimentServiceAndReadsTheStatusBackByKey() {
            ExperimentEventService events = events();
            String key = freshKey();
            String fingerprint = hex(6);
            try (LogCapture logs = new LogCapture()) {
                events.register(registration(key, fingerprint));
                events.expose(exposure(key, fingerprint, "challenger", 1742));
                events.expose(exposure(key, fingerprint, "champion", 9000));
                assertTrue(events.flush(WAIT));
                assertEquals(List.of(), logs.warnings());
                assertEquals(List.of(), logs.errors());
            }

            ExperimentStatusInfo status = experiments().experimentStatus(key).orElseThrow();
            assertEquals(key, status.key());
            assertEquals("running", status.status());
            assertNull(status.endedAt());
            assertNotNull(status.startedAt());
            assertNotNull(status.evaluateAt());
            assertEquals(1, status.revisions().size());
            ExperimentRevision revision = status.revisions().get(0);
            assertEquals(fingerprint, revision.fingerprint());
            assertEquals("running", revision.status());
            assertEquals(20.0, revision.trafficPercent());
            assertNotNull(revision.registeredAt());
            assertNull(revision.endedAt());
        }

        @Test
        void isSafeToResendARepeatedExposureAndRegistration() {
            ExperimentEventService events = events();
            String key = freshKey();
            String fingerprint = hex(6);
            Map<String, Object> once = exposure(key, fingerprint, "challenger", 1742);
            try (LogCapture logs = new LogCapture()) {
                events.register(registration(key, fingerprint));
                events.expose(once);
                assertTrue(events.flush(WAIT));
                events.expose(once);
                events.register(registration(key, fingerprint));
                assertTrue(events.flush(WAIT));
                assertEquals(List.of(), logs.warnings());
                assertEquals(List.of(), logs.errors());
            }
        }

        @Test
        void recordsAnEndingAgainstTheFingerprint() {
            ExperimentEventService events = events();
            String key = freshKey();
            String fingerprint = hex(6);
            String endedAt = Instant.now().toString();
            events.register(registration(key, fingerprint));
            events.ended(Map.of("type", "experiment.ended", "experiment_key", key, "fingerprint", fingerprint,
                    "ended_at", endedAt, "noticed_at", endedAt));
            assertTrue(events.flush(WAIT));

            List<ExperimentRevision> revisions = experiments().experimentStatus(key).orElseThrow().revisions();
            assertEquals(1, revisions.size());
            assertNotNull(revisions.get(0).endedAt());
        }

        @Test
        void logsARejectedEventByNameWithoutFailingTheRestOfTheBatch() {
            ExperimentEventService events = events();
            String key = freshKey();
            String fingerprint = hex(6);
            try (LogCapture logs = new LogCapture()) {
                events.register(registration(key, fingerprint));
                events.expose(exposure(key, fingerprint, "challenger", 20_000));
                assertTrue(events.flush(WAIT));
                List<String> warnings = logs.warnings();
                assertEquals(1, warnings.size(), warnings.toString());
                assertTrue(warnings.get(0).matches("(?s)\\[coolhand-java\\] ⚠️ experiment\\.exposure for \".*\" "
                        + "\\(call_id call-[0-9a-f]+\\) was rejected: .*unit_bucket.*"), warnings.get(0));
            }
            assertEquals(key, experiments().experimentStatus(key).orElseThrow().key());
        }

        @Test
        void statusIsEmptyForAnUnknownKey() {
            events();
            assertTrue(experiments().experimentStatus(freshKey()).isEmpty());
        }

        @Test
        void refusesThePrivateKeyReadsToTheIngestKeyWith401() {
            events();
            assertEquals(401, assertThrows(CoolhandHttpException.class,
                    () -> experiments().listExperiments(ListExperimentsParams.NONE)).status());
        }

        @Test
        void sendsAnExperimentTagOnACapturedLogWithNoWorkloadOrTemplate() {
            events();
            LoggingService logging = new LoggingService(config(INGEST_KEY));
            CallData call = CallData.builder()
                    .timestamp(Instant.now())
                    .method("POST")
                    .url("https://api.openai.com/v1/chat/completions")
                    .requestBody(Map.of("model", "gpt-4o-mini",
                            "messages", List.of(Map.of("role", "user", "content", "java live experiment tag"))))
                    .responseBody(Map.of("choices", List.of(Map.of("message", Map.of("content", "ok")))))
                    .statusCode(200)
                    .protocol("https")
                    .build();
            DeclaredContext tag = DeclaredContext.builder()
                    .experiment(DeclaredExperiment.of(freshKey(), "challenger").withFingerprint(hex(6))).build();

            Optional<LogResponse> result = Coolhand.withContext(tag, () -> BaseService.await(logging.logRequestToApi(
                    call, null, CollectionMethod.MANUAL, null, null, Coolhand.currentContext().orElseThrow())));

            assertEquals(List.of(), result.orElseThrow().warnings());
        }
    }

    @Nested
    class Authentication {
        @Test
        void dropsABatchTheServerRefusesWith401LoggingAnErrorInsteadOfThrowing() {
            assumeTrue(BASE_URL != null, "COOLHAND_LIVE_BASE_URL not set");
            ExperimentEventService events = new ExperimentEventService(config("ch_pub_definitely_not_a_real_key"));
            try (LogCapture logs = new LogCapture()) {
                events.expose(exposure(freshKey(), "abc123", "challenger", 1));
                assertTrue(events.flush(WAIT));
                List<String> errors = logs.errors();
                assertEquals(1, errors.size(), errors.toString());
                assertTrue(errors.get(0).contains("(401)"), errors.get(0));
            }
        }

        @Test
        void statusIsEmptyForAnInvalidKey() {
            assumeTrue(BASE_URL != null, "COOLHAND_LIVE_BASE_URL not set");
            assertTrue(new ExperimentService(config("ch_pub_definitely_not_a_real_key")).experimentStatus("anything").isEmpty());
        }
    }

    @Nested
    class WithThePrivateKey {
        private ExperimentService experiments() {
            assumeTrue(BASE_URL != null && PRIVATE_KEY != null, "COOLHAND_LIVE_BASE_URL and COOLHAND_LIVE_API_KEY not set");
            return new ExperimentService(config(PRIVATE_KEY));
        }

        @Test
        void listsWithPaginationFromTheHeaders() {
            Page<Experiment> page = experiments().listExperiments(ListExperimentsParams.builder().per(2).build());
            assertTrue(page.items().size() <= 2);
            assertEquals(2, page.pagination().perPage());
        }

        @Test
        void rejectsAnUnknownStatusFilterWith422() {
            ExperimentService s = experiments();
            assertEquals(422, assertThrows(CoolhandHttpException.class,
                    () -> s.listExperiments(ListExperimentsParams.builder().status("paused").build())).status());
        }

        @Test
        void registersReadsByIdAndKeyAndCancels() {
            ExperimentService s = experiments();
            String key = freshKey();
            Experiment registered = s.registerExperiment(RegisterExperimentParams.builder()
                    .key(key).name("java live " + key).evaluateAt(Instant.now().plus(Duration.ofDays(7)))
                    .arms(RegisterExperimentArm.champion("control"), RegisterExperimentArm.challenger("variant"))
                    .build()).orElseThrow();
            assertEquals(key, registered.key());
            assertEquals("api", registered.origin());
            assertEquals("running", registered.status());
            assertEquals(key, s.getExperiment(registered.id()).key());
            assertEquals(registered.id(), s.getExperimentByKey(key).id());
            assertEquals("cancelled", s.updateExperiment(registered.id(), UpdateExperimentParams.builder().status("cancelled")
                    .build()).orElseThrow().status());
            assertEquals(422, assertThrows(CoolhandHttpException.class, () -> s.updateExperiment(registered.id(),
                    UpdateExperimentParams.builder().status("concluded").build())).status());
        }

        @Test
        void searchesTheListWithQAndLeavesLiveOffTheListedArms() {
            ExperimentService s = experiments();
            String key = freshKey();
            Experiment registered = s.registerExperiment(RegisterExperimentParams.builder()
                    .key(key).name("java live " + key).evaluateAt(Instant.now().plus(Duration.ofDays(7)))
                    .arms(RegisterExperimentArm.champion("control"), RegisterExperimentArm.challenger("variant"))
                    .build()).orElseThrow();
            try {
                List<Experiment> found = s.listExperiments(ListExperimentsParams.builder().q(key.toUpperCase()).build()).items();
                assertTrue(found.stream().anyMatch(e -> e.id().equals(registered.id())));
                found.forEach(e -> e.arms().forEach(arm -> assertNull(arm.live())));
                assertEquals(List.of(), s.listExperiments(ListExperimentsParams.builder().q("no-such-experiment-" + hex(6))
                        .build()).items());
            } finally {
                s.updateExperiment(registered.id(), UpdateExperimentParams.builder().status("cancelled").build());
            }
        }

        @Test
        void returnsEachArmsLiveTrafficOnTheDetailByIdAndKeyAndOnRegister() {
            ExperimentService s = experiments();
            String key = freshKey();
            Experiment registered = s.registerExperiment(RegisterExperimentParams.builder()
                    .key(key).name("java live " + key).evaluateAt(Instant.now().plus(Duration.ofDays(7)))
                    .arms(RegisterExperimentArm.champion("control"), RegisterExperimentArm.challenger("variant"))
                    .build()).orElseThrow();
            try {
                for (Experiment detail : List.of(registered, s.getExperiment(registered.id()), s.getExperimentByKey(key))) {
                    assertEquals(2, detail.arms().size());
                    for (ExperimentArm arm : detail.arms()) {
                        ExperimentArmLive live = arm.live();
                        assertNotNull(live.asOf());
                        assertTrue(live.exposures() == null || live.exposures() >= 0);
                        assertEquals(0, live.calls());
                        assertEquals(0, live.failures());
                        for (ExperimentLiveStat stat : List.of(live.cost(), live.latencyMs())) {
                            assertEquals(0, stat.n());
                            assertNull(stat.total());
                            assertNull(stat.mean());
                            assertNull(stat.coverage());
                        }
                    }
                }
            } finally {
                s.updateExperiment(registered.id(), UpdateExperimentParams.builder().status("cancelled").build());
            }
        }

        @Test
        void filtersLogsByExperimentKeyAndArm() {
            assumeTrue(BASE_URL != null && PRIVATE_KEY != null, "COOLHAND_LIVE_BASE_URL and COOLHAND_LIVE_API_KEY not set");
            LoggingService logging = new LoggingService(config(PRIVATE_KEY));
            String unknown = freshKey();
            assertEquals(0, logging.searchLogs(SearchLogsParams.builder().experimentKey(unknown).build()).items().size());
            assertEquals(0, logging.searchLogs(SearchLogsParams.builder().experimentKey(unknown).experimentArm("challenger")
                    .build()).items().size());
            assertEquals(0, logging.searchLogs(SearchLogsParams.builder().experimentArm("no-such-arm-" + hex(6)).build())
                    .items().size());
        }
    }
}
