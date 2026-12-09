package com.coolhandlabs.coolhand.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.coolhandlabs.coolhand.CoolhandHttpException;
import com.coolhandlabs.coolhand.internal.Json;
import com.coolhandlabs.coolhand.model.ExperimentArm;
import com.coolhandlabs.coolhand.model.ExperimentArmScore;
import com.coolhandlabs.coolhand.model.ExperimentAverageScore;
import com.coolhandlabs.coolhand.model.ExperimentDetail;
import com.coolhandlabs.coolhand.model.ExperimentRateScore;
import com.coolhandlabs.coolhand.model.ExperimentResult;
import com.coolhandlabs.coolhand.model.ExperimentRevision;
import com.coolhandlabs.coolhand.model.ExperimentSummary;
import com.coolhandlabs.coolhand.model.ListExperimentsParams;
import com.coolhandlabs.coolhand.model.Page;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * Read-only calls against a real Coolhand server. Skipped unless {@code COOLHAND_LIVE_BASE_URL} and
 * {@code COOLHAND_LIVE_API_KEY} (a private key on that server) are both set.
 */
@EnabledIfEnvironmentVariable(named = "COOLHAND_LIVE_BASE_URL", matches = ".+")
@EnabledIfEnvironmentVariable(named = "COOLHAND_LIVE_API_KEY", matches = ".+")
class ExperimentsLiveTest {
    private static final String BASE_URL = System.getenv("COOLHAND_LIVE_BASE_URL");
    private static final String KEY = System.getenv("COOLHAND_LIVE_API_KEY");

    private static ExperimentService service(String key) {
        return new ExperimentService(ServiceConfig.builder().apiKey(key).baseUrl(BASE_URL).build());
    }

    private static JsonNode rawGet(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(BASE_URL.replaceAll("/+$", "") + path))
                .header("X-API-Key", KEY).header("Accept", "application/json").timeout(Duration.ofSeconds(30))
                .GET().build();
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        return Json.parse(response.body());
    }

    @Test
    void getsAListedExperimentAsTheServerSendsIt() throws Exception {
        Page<ExperimentSummary> page = service(KEY).listExperiments(ListExperimentsParams.builder().per(1).build());
        assertEquals(1, page.pagination().perPage());
        assertFalse(page.items().isEmpty(), "The live client has no experiments to read; this test does not create one.");
        ExperimentSummary listed = page.items().get(0);

        ExperimentDetail detail = service(KEY).getExperiment(listed.id());
        JsonNode raw = rawGet("/api/v2/experiments/" + listed.id());

        assertEquals(listed.id(), detail.summary().id());
        assertEquals(listed.key(), detail.summary().key());
        assertEquals(listed.arms(), detail.summary().arms());
        assertSummaryMatches(raw, detail.summary(), Set.of("result", "revisions"));
        assertResultMatches(raw.get("result"), detail.result());
        assertRevisionsMatch(raw.get("revisions"), detail.revisions());
    }

    private static final Set<String> SUMMARY_FIELDS = Set.of("id", "key", "name", "hypothesis", "kind", "origin",
            "status", "primary_metric", "workload_id", "started_at", "evaluate_at", "ended_at", "evaluated_at", "verdict",
            "recommended_arm_key", "arms");
    private static final Set<String> RATE_FIELDS = Set.of("n", "conversions", "value", "delta", "z", "confidence",
            "p_winner", "note");
    private static final Set<String> AVERAGE_FIELDS = Set.of("n", "mean", "stddev", "value", "delta", "z", "confidence",
            "p_winner", "note");

    // Read straight off the raw body, so the assertions don't go through the parser under test.
    private static JsonNode rawValue(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value;
    }

    private static String rawText(JsonNode node, String field) {
        JsonNode value = rawValue(node, field);
        return value == null ? null : value.textValue();
    }

    private static Double rawNumber(JsonNode node, String field) {
        JsonNode value = rawValue(node, field);
        return value == null ? null : value.doubleValue();
    }

    private static void assertExtrasMatch(JsonNode raw, Set<String> declared, Map<String, JsonNode> extras) {
        Map<String, JsonNode> expected = new LinkedHashMap<>();
        raw.properties().forEach(field -> {
            if (!declared.contains(field.getKey())) {
                expected.put(field.getKey(), field.getValue());
            }
        });
        assertEquals(expected, extras);
    }

    private static void assertSummaryMatches(JsonNode raw, ExperimentSummary summary, Set<String> alsoKnown) {
        assertEquals(rawText(raw, "id"), summary.id());
        assertEquals(rawText(raw, "key"), summary.key());
        assertEquals(rawText(raw, "name"), summary.name());
        assertEquals(rawText(raw, "hypothesis"), summary.hypothesis());
        assertEquals(rawText(raw, "kind"), summary.kind());
        assertEquals(rawText(raw, "origin"), summary.origin());
        assertEquals(rawText(raw, "status"), summary.status());
        assertEquals(rawText(raw, "primary_metric"), summary.primaryMetric());
        assertEquals(rawText(raw, "workload_id"), summary.workloadId());
        assertEquals(rawText(raw, "started_at"), summary.startedAt());
        assertEquals(rawText(raw, "evaluate_at"), summary.evaluateAt());
        assertEquals(rawText(raw, "ended_at"), summary.endedAt());
        assertEquals(rawText(raw, "evaluated_at"), summary.evaluatedAt());
        assertEquals(rawText(raw, "verdict"), summary.verdict());
        assertEquals(rawText(raw, "recommended_arm_key"), summary.recommendedArmKey());
        JsonNode rawArms = raw.get("arms");
        assertEquals(rawArms.size(), summary.arms().size());
        for (int i = 0; i < rawArms.size(); i++) {
            JsonNode rawArm = rawArms.get(i);
            ExperimentArm arm = summary.arms().get(i);
            assertEquals(rawText(rawArm, "key"), arm.key());
            assertEquals(rawText(rawArm, "name"), arm.name());
            assertEquals(rawText(rawArm, "role"), arm.role());
            assertEquals(rawText(rawArm, "arm_type"), arm.armType());
            assertEquals(rawText(rawArm, "template_id"), arm.templateId());
            assertEquals(rawValue(rawArm, "declared"), arm.declared());
            assertExtrasMatch(rawArm, Set.of("key", "name", "role", "arm_type", "template_id", "declared"),
                    arm.additionalProperties());
        }
        Set<String> declared = new HashSet<>(SUMMARY_FIELDS);
        declared.addAll(alsoKnown);
        assertExtrasMatch(raw, declared, summary.additionalProperties());
    }

    private static void assertResultMatches(JsonNode raw, ExperimentResult result) {
        if (raw == null || raw.isNull()) {
            assertEquals(ExperimentResult.NOT_EVALUATED, result);
            return;
        }
        JsonNode rawWindow = rawValue(raw, "window");
        assertEquals(rawWindow != null, result.window().isPresent());
        result.window().ifPresent(w -> {
            assertEquals(rawText(rawWindow, "from"), w.from());
            assertEquals(rawText(rawWindow, "to"), w.to());
            assertExtrasMatch(rawWindow, Set.of("from", "to"), w.additionalProperties());
        });
        JsonNode rawMetrics = rawValue(raw, "metrics");
        assertEquals(rawMetrics != null, result.metrics().isPresent());
        result.metrics().ifPresent(m -> {
            Map<String, Map<String, ? extends ExperimentArmScore>> declared = Map.of(
                    "correctness_pass_rate", m.correctnessPassRate(), "feedback", m.feedback(), "failures", m.failures(),
                    "correctness_score", m.correctnessScore(), "cost", m.cost(), "latency", m.latency());
            declared.forEach((metric, arms) -> {
                JsonNode rawArms = rawValue(rawMetrics, metric);
                List<String> rawKeys = new ArrayList<>();
                if (rawArms != null) {
                    rawArms.fieldNames().forEachRemaining(rawKeys::add);
                }
                assertEquals(rawKeys, List.copyOf(arms.keySet()), metric);
                arms.forEach((arm, score) -> assertScoreMatches(rawArms.get(arm), score));
            });
            assertExtrasMatch(rawMetrics, declared.keySet(), m.additionalProperties());
        });
        assertExtrasMatch(raw, Set.of("window", "metrics"), result.additionalProperties());
    }

    private static void assertScoreMatches(JsonNode raw, ExperimentArmScore score) {
        assertEquals(raw.get("n").longValue(), score.n());
        assertEquals(rawNumber(raw, "value"), score.value());
        assertEquals(rawNumber(raw, "delta"), score.delta());
        assertEquals(rawNumber(raw, "z"), score.z());
        assertEquals(rawNumber(raw, "confidence"), score.confidence());
        assertEquals(rawNumber(raw, "p_winner"), score.pWinner());
        assertEquals(rawText(raw, "note"), score.note());
        if (score instanceof ExperimentRateScore rate) {
            assertEquals(raw.get("conversions").longValue(), rate.conversions());
            assertExtrasMatch(raw, RATE_FIELDS, rate.additionalProperties());
        } else if (score instanceof ExperimentAverageScore average) {
            assertEquals(rawNumber(raw, "mean"), average.mean());
            assertEquals(rawNumber(raw, "stddev"), average.stddev());
            assertExtrasMatch(raw, AVERAGE_FIELDS, average.additionalProperties());
        }
    }

    private static void assertRevisionsMatch(JsonNode raw, List<ExperimentRevision> revisions) {
        int size = raw == null || raw.isNull() ? 0 : raw.size();
        assertEquals(size, revisions.size());
        for (int i = 0; i < size; i++) {
            JsonNode rawRevision = raw.get(i);
            ExperimentRevision revision = revisions.get(i);
            assertEquals(rawText(rawRevision, "fingerprint"), revision.fingerprint());
            assertEquals(rawText(rawRevision, "status"), revision.status());
            assertEquals(rawNumber(rawRevision, "traffic_percent"), revision.trafficPercent());
            assertEquals(rawText(rawRevision, "registered_at"), revision.registeredAt());
            assertEquals(rawText(rawRevision, "ended_at"), revision.endedAt());
            assertExtrasMatch(rawRevision,
                    Set.of("fingerprint", "status", "traffic_percent", "registered_at", "ended_at"),
                    revision.additionalProperties());
        }
    }

    @Test
    void throwsA404ForAnUnknownExperimentId() {
        assertEquals(404, assertThrows(CoolhandHttpException.class,
                () -> service(KEY).getExperiment("nosuchexperiment")).status());
    }

    @Test
    void refusesBothReadsToAnInvalidKey() {
        ExperimentService invalid = service("ch_definitely_not_a_real_key");
        assertEquals(401, assertThrows(CoolhandHttpException.class, () -> invalid.listExperiments(null)).status());
        assertEquals(401, assertThrows(CoolhandHttpException.class, () -> invalid.getExperiment("anything")).status());
    }
}
