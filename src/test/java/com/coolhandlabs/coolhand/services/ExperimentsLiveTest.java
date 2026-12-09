package com.coolhandlabs.coolhand.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.coolhandlabs.coolhand.CoolhandHttpException;
import com.coolhandlabs.coolhand.internal.Json;
import com.coolhandlabs.coolhand.model.ExperimentArm;
import com.coolhandlabs.coolhand.model.ExperimentArmScore;
import com.coolhandlabs.coolhand.model.ExperimentDetail;
import com.coolhandlabs.coolhand.model.ExperimentResult;
import com.coolhandlabs.coolhand.model.ExperimentSummary;
import com.coolhandlabs.coolhand.model.ListExperimentsParams;
import com.coolhandlabs.coolhand.model.Page;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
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
                .header("X-API-Key", KEY).header("Accept", "application/json").GET().build();
        HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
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
        assertEquals(raw.get("revisions").size(), detail.revisions().size());
    }

    private static void assertSummaryMatches(JsonNode raw, ExperimentSummary summary, Set<String> alsoKnown) {
        assertEquals(Json.text(raw, "id"), summary.id());
        assertEquals(Json.text(raw, "key"), summary.key());
        assertEquals(Json.text(raw, "name"), summary.name());
        assertEquals(Json.text(raw, "hypothesis"), summary.hypothesis());
        assertEquals(Json.text(raw, "kind"), summary.kind());
        assertEquals(Json.text(raw, "origin"), summary.origin());
        assertEquals(Json.text(raw, "status"), summary.status());
        assertEquals(Json.text(raw, "primary_metric"), summary.primaryMetric());
        assertEquals(Json.text(raw, "workload_id"), summary.workloadId());
        assertEquals(Json.text(raw, "started_at"), summary.startedAt());
        assertEquals(Json.text(raw, "evaluate_at"), summary.evaluateAt());
        assertEquals(Json.text(raw, "ended_at"), summary.endedAt());
        assertEquals(Json.text(raw, "evaluated_at"), summary.evaluatedAt());
        assertEquals(Json.text(raw, "verdict"), summary.verdict());
        assertEquals(Json.text(raw, "recommended_arm_key"), summary.recommendedArmKey());
        List<ExperimentArm> arms = Json.array(raw, "arms", "test").stream().map(ExperimentArm::fromJson).toList();
        assertEquals(arms, summary.arms());
        for (Map.Entry<String, JsonNode> field : raw.properties()) {
            boolean declared = Set.of("id", "key", "name", "hypothesis", "kind", "origin", "status", "primary_metric",
                    "workload_id", "started_at", "evaluate_at", "ended_at", "evaluated_at", "verdict",
                    "recommended_arm_key", "arms").contains(field.getKey()) || alsoKnown.contains(field.getKey());
            assertEquals(declared ? null : field.getValue(), summary.additionalProperties().get(field.getKey()), field.getKey());
        }
    }

    private static void assertResultMatches(JsonNode raw, ExperimentResult result) {
        assertEquals(raw.has("window"), result.window().isPresent());
        result.window().ifPresent(w -> {
            assertEquals(Json.text(raw.get("window"), "from"), w.from());
            assertEquals(Json.text(raw.get("window"), "to"), w.to());
        });
        assertEquals(raw.has("metrics"), result.metrics().isPresent());
        result.metrics().ifPresent(m -> {
            Map<String, Map<String, ? extends ExperimentArmScore>> declared = Map.of(
                    "correctness_pass_rate", m.correctnessPassRate(), "feedback", m.feedback(), "failures", m.failures(),
                    "correctness_score", m.correctnessScore(), "cost", m.cost(), "latency", m.latency());
            declared.forEach((metric, arms) -> arms.forEach((arm, score) -> {
                JsonNode rawScore = raw.get("metrics").get(metric).get(arm);
                assertEquals(rawScore.get("n").longValue(), score.n());
                assertEquals(Json.number(rawScore, "value", "test"), score.value());
                assertEquals(Json.number(rawScore, "p_winner", "test"), score.pWinner());
            }));
        });
        for (Map.Entry<String, JsonNode> field : raw.properties()) {
            boolean declared = field.getKey().equals("window") || field.getKey().equals("metrics");
            assertEquals(declared ? null : field.getValue(), result.additionalProperties().get(field.getKey()), field.getKey());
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
