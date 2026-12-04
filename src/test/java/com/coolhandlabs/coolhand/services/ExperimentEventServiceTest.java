package com.coolhandlabs.coolhand.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.coolhandlabs.coolhand.internal.Background;
import com.coolhandlabs.coolhand.internal.Json;
import com.coolhandlabs.coolhand.internal.Log;
import com.coolhandlabs.coolhand.support.FakeServer;
import com.coolhandlabs.coolhand.support.LogCapture;
import com.coolhandlabs.coolhand.support.TestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ExperimentEventServiceTest {
    private static final Duration WAIT = Duration.ofSeconds(10);
    private final FakeServer api = new FakeServer();

    @AfterEach
    void close() {
        api.close();
    }

    private ServiceConfig.Builder config() {
        return ServiceConfig.builder().apiKey(TestSupport.API_KEY).baseUrl(api.baseUrl());
    }

    private ExperimentEventService service() {
        return new ExperimentEventService(config().build(), Duration.ofMillis(50));
    }

    private ExperimentEventService loud() {
        return new ExperimentEventService(config().silent(false).build(), Duration.ofMillis(50));
    }

    static Map<String, Object> exposure(String callId) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("type", "experiment.exposure");
        e.put("experiment_key", "TicketTriage#call/haiku");
        e.put("fingerprint", "3f9a");
        e.put("arm", "challenger");
        e.put("unit_bucket", 1742);
        e.put("traffic_percent", 20.0);
        e.put("call_id", callId);
        e.put("occurred_at", "2026-12-02T00:00:00Z");
        return e;
    }

    static Map<String, Object> registration(String fingerprint) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("type", "experiment.registered");
        e.put("experiment_key", "TicketTriage#call/haiku");
        e.put("fingerprint", fingerprint);
        e.put("hypothesis", Map.of("text", "cheaper"));
        e.put("window", Map.of("ends_at", "2026-12-09T00:00:00Z"));
        e.put("traffic_percent", 20);
        e.put("challenger", Map.of("changed", List.of("model")));
        e.put("sent_at", "2026-12-02T00:00:00Z");
        return e;
    }

    static Map<String, Object> ending(String fingerprint) {
        return Map.of("type", "experiment.ended", "experiment_key", "TicketTriage#call/haiku", "fingerprint", fingerprint,
                "ended_at", "2026-12-09T00:00:00Z");
    }

    private static List<String> callIds(JsonNode body) {
        List<String> ids = new ArrayList<>();
        body.path("events").forEach(e -> ids.add(e.path("call_id").asText(e.path("fingerprint").asText())));
        return ids;
    }

    private List<JsonNode> bodies() {
        List<JsonNode> out = new ArrayList<>();
        api.drain().forEach(r -> out.add(r.json()));
        return out;
    }

    /** Holds every request until released, so events can be queued behind one in flight. */
    private CountDownLatch blockRequests() {
        CountDownLatch release = new CountDownLatch(1);
        api.on("/api/v2/experiment_events", (req, ex) -> {
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            FakeServer.json(202, "{\"results\":[]}").respond(req, ex);
        });
        return release;
    }

    @Test
    void targetsTheExperimentEventsEndpoint() {
        assertEquals(api.baseUrl() + "/api/v2/experiment_events", service().getApiEndpoint());
    }

    @Test
    void sendsEachEventUnchangedWithTheConfiguredKeyWithoutAFlush() {
        ExperimentEventService s = service();
        Map<String, Object> event = registration("3f9a");
        event.put("squishling_version", "1.2.3");
        s.register(event);
        FakeServer.Received r = api.take();
        assertEquals("POST", r.method());
        assertEquals("/api/v2/experiment_events", r.path());
        assertEquals(TestSupport.API_KEY, r.header("X-API-Key"));
        assertEquals(TestSupport.json("{\"events\":[" + com.coolhandlabs.coolhand.internal.Json.stringify(event) + "]}"),
                r.json());
        assertTrue(s.flush(WAIT));
    }

    @Test
    void sendsEventsQueuedWhileARequestIsInFlightTogetherAndInOrder() {
        CountDownLatch release = blockRequests();
        ExperimentEventService s = service();
        s.expose(exposure("c0"));
        api.take();
        s.register(registration("aa"));
        s.expose(exposure("c1"));
        s.ended(ending("aa"));
        release.countDown();
        assertTrue(s.flush(WAIT));
        assertEquals(List.of(List.of("aa", "c1", "aa")), bodies().stream().map(ExperimentEventServiceTest::callIds).toList());
    }

    @Test
    void splitsABacklogIntoRequestsOfAtMost500() {
        CountDownLatch release = blockRequests();
        ExperimentEventService s = service();
        s.expose(exposure("first"));
        api.take();
        for (int i = 0; i < 1_200; i++) {
            s.expose(exposure("c" + i));
        }
        release.countDown();
        assertTrue(s.flush(WAIT));
        List<JsonNode> bodies = bodies();
        assertEquals(List.of(500, 500, 200), bodies.stream().map(b -> b.path("events").size()).toList());
        assertEquals("c0", callIds(bodies.get(0)).get(0));
        assertEquals("c1199", callIds(bodies.get(2)).get(199));
    }

    @Test
    void sendsAtMost50RegistrationsAndEndingsPerRequestHoldingTheRestInOrder() {
        CountDownLatch release = blockRequests();
        ExperimentEventService s = service();
        s.expose(exposure("first"));
        api.take();
        for (int i = 0; i < 40; i++) {
            s.register(registration("r" + i));
        }
        for (int i = 0; i < 20; i++) {
            s.ended(ending("e" + i));
        }
        s.expose(exposure("x"));
        release.countDown();
        assertTrue(s.flush(WAIT));
        List<JsonNode> bodies = bodies();
        assertEquals(2, bodies.size());
        List<String> first = callIds(bodies.get(0));
        assertEquals(51, first.size());
        assertEquals("e9", first.get(49));
        assertEquals("x", first.get(50));
        assertEquals("e10", callIds(bodies.get(1)).get(0));
        assertEquals(10, bodies.get(1).path("events").size());
    }

    @Test
    void keepsEachRequestUnderTheBodyLimit() {
        CountDownLatch release = blockRequests();
        ExperimentEventService s = service();
        s.expose(exposure("first"));
        api.take();
        List<String> sent = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            Map<String, Object> big = exposure("big" + i);
            big.put("facts", Map.of("error_message", "x".repeat(120 * 1024)));
            s.expose(big);
            sent.add("big" + i);
        }
        release.countDown();
        assertTrue(s.flush(WAIT));
        List<FakeServer.Received> requests = api.drain();
        assertEquals(2, requests.size());
        for (FakeServer.Received r : requests) {
            assertTrue(r.body().length <= ExperimentEventService.MAX_BATCH_BYTES, String.valueOf(r.body().length));
        }
        assertEquals(sent, requests.stream().flatMap(r -> callIds(r.json()).stream()).toList());
    }

    @Test
    void sendsAnEventOfExactlyThePerEventLimitAndDropsOneByteMoreWithAWarning() {
        try (LogCapture logs = new LogCapture()) {
            ExperimentEventService s = loud();
            s.expose(exposureOfSize("at-limit", ExperimentEventService.MAX_EVENT_BYTES));
            s.expose(exposureOfSize("over-limit", ExperimentEventService.MAX_EVENT_BYTES + 1));
            assertTrue(s.flush(WAIT));
            assertEquals(List.of("at-limit"), bodies().stream().flatMap(b -> callIds(b).stream()).toList());
            assertEquals(1, logs.warningsContaining("larger than the 128KB per-event limit").size());
        }
    }

    private static Map<String, Object> exposureOfSize(String callId, int bytes) {
        Map<String, Object> event = exposure(callId);
        event.put("facts", Map.of("blob", ""));
        int padding = bytes - Json.stringify(event).getBytes(StandardCharsets.UTF_8).length;
        event.put("facts", Map.of("blob", "x".repeat(padding)));
        return event;
    }

    @Test
    void sendsWhatWasQueuedNotWhatTheCallerChangedAfterwards() {
        CountDownLatch release = blockRequests();
        ExperimentEventService s = service();
        s.expose(exposure("first"));
        api.take();
        Map<String, Object> event = exposure("before");
        s.expose(event);
        event.put("call_id", "after");
        release.countDown();
        assertTrue(s.flush(WAIT));
        assertEquals(List.of("before"), callIds(bodies().get(0)));
    }

    @Test
    void dropsAnEventWhoseTypeDoesNotMatchTheMethodAndWarns() {
        try (LogCapture logs = new LogCapture()) {
            ExperimentEventService s = loud();
            s.register(exposure("c1"));
            s.expose(null);
            s.ended(Map.of());
            assertTrue(s.flush(WAIT));
            assertNull(api.poll(Duration.ofMillis(100)));
            assertEquals(3, logs.warningsContaining("dropped an experiment event: expected type").size());
        }
    }

    /** Jackson fails to serialise this. */
    public static final class Unserializable {
        public String getValue() {
            throw new IllegalStateException("boom");
        }
    }

    @Test
    void dropsAnUnserializableEventWithoutSinkingTheRest() {
        try (LogCapture logs = new LogCapture()) {
            ExperimentEventService s = loud();
            Map<String, Object> bad = exposure("bad");
            bad.put("facts", Map.of("x", new Unserializable()));
            s.expose(bad);
            s.expose(exposure("good"));
            assertTrue(s.flush(WAIT));
            assertEquals(List.of("good"), callIds(api.take().json()));
            assertEquals(1, logs.warningsContaining("dropped an experiment.exposure event").size());
        }
    }

    @Test
    void dropsAnEventThatContainsItselfAtOnceWithoutSinkingTheRest() {
        try (LogCapture logs = new LogCapture()) {
            ExperimentEventService s = loud();
            Map<String, Object> bad = exposure("bad");
            Map<String, Object> facts = new LinkedHashMap<>();
            facts.put("a", facts);
            facts.put("b", facts);
            bad.put("facts", facts);
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> s.expose(bad));
            s.expose(exposure("good"));
            assertTrue(s.flush(WAIT));
            assertEquals(List.of("good"), callIds(api.take().json()));
            assertEquals(1, logs.warningsContaining("dropped an experiment.exposure event: event contains a cycle").size(),
                    logs.warnings().toString());
        }
    }

    // An exposure whose maps nest `levels` deep, the event itself included.
    private static Map<String, Object> nestedExposure(String callId, int levels) {
        Map<String, Object> event = exposure(callId);
        Map<String, Object> level = new LinkedHashMap<>();
        event.put("facts", level);
        for (int i = 2; i < levels; i++) {
            Map<String, Object> next = new LinkedHashMap<>();
            level.put("next", next);
            level = next;
        }
        return event;
    }

    @Test
    void sendsAnEventNestedUpToTheDepthCapAndDropsOneNestedDeeperWithoutSinkingTheRest() {
        try (LogCapture logs = new LogCapture()) {
            ExperimentEventService s = loud();
            s.expose(nestedExposure("too-deep", 65));
            s.expose(nestedExposure("at-cap", 64));
            assertTrue(s.flush(WAIT));
            assertEquals(List.of("at-cap"), callIds(api.take().json()));
            assertEquals(1, logs.warningsContaining("dropped an experiment.exposure event: event is nested more than 64 levels deep")
                    .size(), logs.warnings().toString());
        }
    }

    @Test
    void dropsNewEventsOnceTheQueueIsFullWarningOnceUntilItDrains() {
        CountDownLatch release = blockRequests();
        try (LogCapture logs = new LogCapture()) {
            ExperimentEventService s = loud();
            s.expose(exposure("first"));
            api.take();
            for (int i = 0; i < ExperimentEventService.MAX_QUEUED_EVENTS + 5; i++) {
                s.expose(exposure("c" + i));
            }
            assertEquals(1, logs.warningsContaining("queue is full").size());
            // A full queue refuses an event before serializing it, so this one's getter never runs.
            Map<String, Object> unserializable = exposure("unserializable");
            unserializable.put("facts", Map.of("x", new Unserializable()));
            s.expose(unserializable);
            assertEquals(List.of(), logs.warningsContaining("dropped an experiment.exposure event"));
            release.countDown();
            assertTrue(s.flush(WAIT));
            int sent = bodies().stream().mapToInt(b -> b.path("events").size()).sum();
            assertEquals(ExperimentEventService.MAX_QUEUED_EVENTS, sent);

            s.expose(exposure("again"));
            assertTrue(s.flush(WAIT));
            assertEquals(1, logs.warningsContaining("queue is full").size());
        }
    }

    @Test
    void retriesOnceOnA5xxA429OrANetworkErrorButNotOnOther4xx() {
        for (int status : new int[] {500, 503, 429}) {
            AtomicInteger calls = new AtomicInteger();
            api.on("/api/v2/experiment_events", (req, ex) ->
                    FakeServer.json(calls.incrementAndGet() == 1 ? status : 202, "{\"results\":[]}").respond(req, ex));
            ExperimentEventService s = service();
            s.expose(exposure("c" + status));
            assertTrue(s.flush(WAIT));
            assertEquals(2, calls.get(), "status " + status);
            assertEquals(callIds(api.take().json()), callIds(api.take().json()));
        }

        AtomicInteger dropped = new AtomicInteger();
        api.on("/api/v2/experiment_events", (req, ex) -> {
            if (dropped.incrementAndGet() == 1) {
                ex.close(); // no response: the connection is dropped
                return;
            }
            FakeServer.json(202, "{\"results\":[]}").respond(req, ex);
        });
        ExperimentEventService afterDrop = service();
        afterDrop.expose(exposure("dropped"));
        assertTrue(afterDrop.flush(WAIT));
        assertEquals(2, dropped.get(), "network error");
        assertEquals(List.of("dropped"), callIds(api.take().json()));
        assertEquals(List.of("dropped"), callIds(api.take().json()));

        AtomicInteger calls = new AtomicInteger();
        api.on("/api/v2/experiment_events", (req, ex) -> {
            calls.incrementAndGet();
            FakeServer.json(422, "{\"errors\":{\"events\":[\"must be a list\"]}}").respond(req, ex);
        });
        try (LogCapture logs = new LogCapture()) {
            ExperimentEventService s = service();
            s.expose(exposure("c422"));
            assertTrue(s.flush(WAIT));
            assertEquals(1, calls.get());
            assertEquals(1, logs.errors().stream().filter(e -> e.contains("Dropped 1 experiment event(s)")).count());
        }
    }

    @Test
    void retriesThenDropsABatchWhoseResponseBodyStallsAndKeepsSendingAfterwards() throws InterruptedException {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch clientGone = new CountDownLatch(2);
        AtomicInteger calls = new AtomicInteger();
        api.on("/api/v2/experiment_events", (req, ex) -> {
            if (calls.incrementAndGet() <= 2) {
                FakeServer.stalledBody(202, "{\"results\":[]}", release, clientGone).respond(req, ex);
            } else {
                FakeServer.json(202, "{\"results\":[]}").respond(req, ex);
            }
        });
        try (LogCapture logs = new LogCapture()) {
            ExperimentEventService s = new ExperimentEventService(
                    config().requestTimeout(Duration.ofMillis(200)).build(), Duration.ofMillis(50));
            s.expose(exposure("stalled"));
            assertTrue(s.flush(WAIT));
            assertEquals(2, calls.get());
            List<String> errors = logs.errors().stream().filter(e -> e.contains("Dropped 1 experiment event(s)")).toList();
            assertEquals(1, errors.size(), logs.errors().toString());
            assertTrue(errors.get(0).contains("no complete response within 200 ms"), errors.get(0));
            assertTrue(clientGone.await(5, TimeUnit.SECONDS), "both stalled requests' connections were closed");

            s.expose(exposure("next"));
            assertTrue(s.flush(WAIT));
            assertEquals(List.of(List.of("stalled"), List.of("stalled"), List.of("next")),
                    bodies().stream().map(ExperimentEventServiceTest::callIds).toList());
        } finally {
            release.countDown();
        }
    }

    @Test
    void waitsTheRetryDelayAndDropsTheBatchWithAnErrorEvenWhenSilentWhenTheRetryFailsToo() {
        List<Long> at = new ArrayList<>();
        api.on("/api/v2/experiment_events", (req, ex) -> {
            synchronized (at) {
                at.add(System.nanoTime());
            }
            FakeServer.json(502, "{}").respond(req, ex);
        });
        try (LogCapture logs = new LogCapture()) {
            ExperimentEventService s = new ExperimentEventService(config().build(), Duration.ofMillis(300));
            s.expose(exposure("c"));
            assertTrue(s.flush(WAIT));
            assertEquals(2, at.size());
            assertTrue(at.get(1) - at.get(0) >= Duration.ofMillis(300).toNanos());
            List<String> errors = logs.errors().stream().filter(e -> e.contains("Dropped 1 experiment event(s)")).toList();
            assertEquals(1, errors.size());
            assertTrue(errors.get(0).contains("(502)"));
            assertFalse(errors.get(0).contains(TestSupport.API_KEY));
        }

        ExperimentEventService unreachable = new ExperimentEventService(
                config().baseUrl("http://127.0.0.1:1").build(), Duration.ofMillis(10));
        unreachable.expose(exposure("c"));
        assertTrue(unreachable.flush(WAIT));
    }

    @Test
    void warnsOncePerRejectedEventNamingItByTypeKeyAndId() {
        CountDownLatch release = blockRequestsThenDelegate();
        try (LogCapture logs = new LogCapture()) {
            ExperimentEventService s = loud();
            s.expose(exposure("first"));
            api.take();
            s.register(registration("aa"));
            s.expose(exposure("c1"));
            s.expose(exposure("c2"));
            release.countDown();
            assertTrue(s.flush(WAIT));
            List<String> rejected = logs.warningsContaining("was rejected");
            assertEquals(2, rejected.size(), rejected.toString());
            assertTrue(rejected.get(0).contains("experiment.exposure for \"TicketTriage#call/haiku\" (call_id c1) was rejected"));
            assertTrue(rejected.get(0).contains("unit_bucket"));
            assertTrue(rejected.get(1).contains("experiment event 7 was rejected"));
        }
    }

    private CountDownLatch blockRequestsThenDelegate() {
        FakeServer.Responder results = FakeServer.json(202, "{\"results\":["
                + "{\"index\":0,\"type\":\"experiment.registered\",\"status\":\"accepted\",\"errors\":null},"
                + "{\"index\":1,\"type\":\"experiment.exposure\",\"status\":\"rejected\",\"errors\":{\"unit_bucket\":[\"too big\"]}},"
                + "{\"index\":2,\"type\":\"experiment.exposure\",\"status\":\"duplicate\",\"errors\":null},"
                + "{\"index\":7,\"type\":null,\"status\":\"rejected\",\"errors\":{\"type\":[\"unknown\"]}}]}");
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        api.on("/api/v2/experiment_events", (req, ex) -> {
            if (calls.incrementAndGet() == 1) {
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                FakeServer.json(202, "{\"results\":[]}").respond(req, ex);
            } else {
                results.respond(req, ex);
            }
        });
        return release;
    }

    @Test
    void warnsWithoutThrowingWhenTheResultsAreUnreadableAndStaysQuietWhenSilent() {
        api.on("/api/v2/experiment_events", FakeServer.json(202, "not json"));
        try (LogCapture logs = new LogCapture()) {
            ExperimentEventService s = loud();
            s.expose(exposure("c"));
            assertTrue(s.flush(WAIT));
            assertEquals(1, logs.warningsContaining("could not read the results").size());

            ExperimentEventService quiet = service();
            quiet.expose(exposure("c"));
            quiet.register(exposure("wrong type"));
            assertTrue(quiet.flush(WAIT));
            assertEquals(1, logs.warnings().size());
        }
    }

    @Test
    void sendsNothingOnADryRunAndFlushStillReturns() {
        ExperimentEventService s = new ExperimentEventService(config().dryRun(true).build());
        s.expose(exposure("c"));
        assertTrue(s.flush(WAIT));
        s.expose(exposure("d"));
        assertTrue(s.flush(WAIT));
        assertNull(api.poll(Duration.ofMillis(100)));
    }

    @Test
    void flushReturnsAtOnceWithNothingQueuedAndKeepsSendingAfterwards() {
        ExperimentEventService s = service();
        assertTrue(s.isIdle());
        assertTrue(s.flush(Duration.ZERO));
        s.expose(exposure("a"));
        assertTrue(s.flush(WAIT));
        s.expose(exposure("b"));
        assertTrue(s.flush(WAIT));
        assertEquals(List.of("a"), callIds(api.take().json()));
        assertEquals(List.of("b"), callIds(api.take().json()));
    }

    @Test
    void flushTimesOutWhileARequestIsStillInFlight() {
        CountDownLatch release = blockRequests();
        ExperimentEventService s = service();
        s.expose(exposure("a"));
        assertFalse(s.flush(Duration.ofMillis(100)));
        release.countDown();
        assertTrue(s.flush(WAIT));
    }

    @Test
    void sendsJavaTimeValuesAsIso8601StringsAnywhereInTheEvent() {
        ExperimentEventService s = service();
        Map<String, Object> event = registration("3f9a");
        event.put("sent_at", Instant.parse("2026-12-02T10:11:12.345678Z"));
        event.put("window", Map.of("ends_at", OffsetDateTime.parse("2026-12-09T02:00:00+02:00")));
        event.put("noticed", List.of(ZonedDateTime.parse("2026-12-02T00:00:00Z[UTC]"), LocalDate.parse("2026-12-02")));
        Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("GMT+02:00"));
        calendar.setTimeInMillis(Instant.parse("2026-12-03T00:00:00.250Z").toEpochMilli());
        event.put("legacy", List.of(Date.from(Instant.parse("2026-12-02T01:02:03.456Z")),
                new java.sql.Date(Instant.parse("2026-12-02T00:00:00Z").toEpochMilli()), calendar));
        s.register(event);
        assertTrue(s.flush(WAIT));
        JsonNode sent = api.take().json().path("events").get(0);
        assertEquals("2026-12-02T10:11:12.345Z", sent.path("sent_at").asText());
        assertEquals("2026-12-09T00:00:00.000Z", sent.path("window").path("ends_at").asText());
        assertEquals(TestSupport.json("[\"2026-12-02T00:00:00.000Z\",\"2026-12-02\"]"), sent.path("noticed"));
        assertEquals(TestSupport.json("[\"2026-12-02T01:02:03.456Z\",\"2026-12-02T00:00:00.000Z\",\"2026-12-03T00:00:00.250Z\"]"),
                sent.path("legacy"));
        assertEquals("cheaper", sent.path("hypothesis").path("text").asText());
        assertEquals(20, sent.path("traffic_percent").asInt());
    }

    @Test
    void takesTheEventBackOutOfTheQueueWhenTheSenderCannotStart() {
        try (LogCapture logs = new LogCapture()) {
            ExperimentEventService s = new ExperimentEventService(config().silent(false).build(), Duration.ofMillis(50),
                    task -> {
                        throw new RejectedExecutionException("executor shut down");
                    });
            s.expose(exposure("a"));
            assertTrue(s.isIdle());
            assertTrue(s.flush(Duration.ZERO));
            assertEquals(1, logs.warningsContaining("dropped an experiment.exposure event").size(), logs.warnings().toString());
            assertNull(api.poll(Duration.ofMillis(100)));
        }
    }

    @Test
    void anInterruptMidRetryCutsTheDelayShortWithoutDroppingThatBatchOrTheNext() {
        AtomicInteger calls = new AtomicInteger();
        api.on("/api/v2/experiment_events", (req, ex) ->
                FakeServer.json(calls.incrementAndGet() == 1 ? 503 : 202, "{\"results\":[]}").respond(req, ex));
        AtomicReference<Thread> sender = new AtomicReference<>();
        try (LogCapture logs = new LogCapture()) {
            ExperimentEventService s = new ExperimentEventService(config().build(), Duration.ofMinutes(5), task -> {
                Thread t = new Thread(task, "experiment-sender-test");
                t.setDaemon(true);
                sender.set(t);
                t.start();
            });
            s.expose(exposure("first"));
            api.take();
            s.expose(exposure("second"));
            assertTrue(Background.awaitCondition(() -> sender.get().getState() == Thread.State.TIMED_WAITING, WAIT));
            sender.get().interrupt();
            assertTrue(s.flush(WAIT));
            assertEquals(List.of(List.of("first"), List.of("second")),
                    bodies().stream().map(ExperimentEventServiceTest::callIds).toList());
            assertEquals(List.of(), logs.errors());
        }
    }

    @Test
    void startsANewSenderForWhatIsLeftWhenTheSenderDies() {
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        api.on("/api/v2/experiment_events", (req, ex) -> {
            if (calls.incrementAndGet() == 1) {
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                FakeServer.json(422, "{}").respond(req, ex);
            } else {
                FakeServer.json(202, "{\"results\":[]}").respond(req, ex);
            }
        });
        // An Error out of the logger, while the dropped first batch is reported, kills the sender.
        Logger logger = Logger.getLogger(Log.LOGGER_NAME);
        Handler failing = new Handler() {
            private boolean thrown;

            @Override
            public synchronized void publish(LogRecord record) {
                if (!thrown && record.getMessage().contains("Dropped")) {
                    thrown = true;
                    throw new Error("simulated sender failure");
                }
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        };
        logger.addHandler(failing);
        try {
            ExperimentEventService s = service();
            s.expose(exposure("first"));
            api.take();
            s.expose(exposure("second"));
            release.countDown();
            assertTrue(s.flush(WAIT));
            assertEquals(List.of("second"), callIds(api.take().json()));
        } finally {
            logger.removeHandler(failing);
        }
    }
}
