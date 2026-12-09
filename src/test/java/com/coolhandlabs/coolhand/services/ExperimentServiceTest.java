package com.coolhandlabs.coolhand.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.coolhandlabs.coolhand.CoolhandException;
import com.coolhandlabs.coolhand.CoolhandHttpException;
import com.coolhandlabs.coolhand.model.ExperimentArm;
import com.coolhandlabs.coolhand.model.ExperimentAverageScore;
import com.coolhandlabs.coolhand.model.ExperimentDetail;
import com.coolhandlabs.coolhand.model.ExperimentRateScore;
import com.coolhandlabs.coolhand.model.ExperimentResult;
import com.coolhandlabs.coolhand.model.ExperimentResultMetrics;
import com.coolhandlabs.coolhand.model.ExperimentRevision;
import com.coolhandlabs.coolhand.model.ExperimentSummary;
import com.coolhandlabs.coolhand.model.ExperimentWindow;
import com.coolhandlabs.coolhand.model.ListExperimentsParams;
import com.coolhandlabs.coolhand.model.Page;
import com.coolhandlabs.coolhand.support.FakeServer;
import com.coolhandlabs.coolhand.support.TestSupport;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ExperimentServiceTest {
    // A real evaluated GET /api/v2/experiments/{id} response, from the server's Experiments::Evaluator.
    private static final String EVALUATED = """
            {"arms":[{"key":"champion","name":"Sonnet","role":"champion","arm_type":"template",
              "template_id":"3ld1kyvcz94w","declared":null},
             {"key":"challenger","name":"Haiku","role":"challenger","arm_type":"metadata_tag","template_id":null,
              "declared":{"experiment":{"key":"TicketTriage#call/haiku_is_enough","arm":"challenger"}}}],
             "ended_at":null,"evaluate_at":"2026-12-24T14:02:30Z","evaluated_at":"2026-12-09T14:02:31Z",
             "hypothesis":"Haiku triages as well as Sonnet, for less.","id":"yepkmpms9kgv",
             "key":"TicketTriage#call/haiku_is_enough","kind":"custom","name":"Haiku is enough","origin":"api",
             "primary_metric":"correctness_pass_rate","recommended_arm_key":"challenger",
             "result":{"window":{"to":"2026-12-09T14:02:31Z","from":"2026-12-04T14:02:30Z"},
              "metrics":{
               "cost":{
                "champion":{"n":394,"z":null,"mean":0.0042,"note":null,"delta":null,"value":0.0042,"stddev":0.0011,
                 "p_winner":0.0,"confidence":null},
                "challenger":{"n":375,"z":-57.35,"mean":0.0009,"note":null,"delta":-0.0033,"value":0.0009,
                 "stddev":0.0003,"p_winner":1.0,"confidence":0.99}},
               "latency":{
                "champion":{"n":394,"z":null,"mean":1850.0,"note":null,"delta":null,"value":1850.0,"stddev":420.0,
                 "p_winner":0.0,"confidence":null},
                "challenger":{"n":375,"z":-37.511,"mean":910.0,"note":null,"delta":-940.0,"value":910.0,
                 "stddev":260.0,"p_winner":1.0,"confidence":0.99}},
               "failures":{
                "champion":{"n":400,"z":null,"note":null,"delta":null,"value":0.015,"p_winner":0.419,
                 "confidence":null,"conversions":6},
                "challenger":{"n":380,"z":-0.218,"note":null,"delta":-0.001842,"value":0.013158,"p_winner":0.581,
                 "confidence":null,"conversions":5}},
               "feedback":{
                "champion":{"n":120,"z":null,"note":null,"delta":null,"value":0.8,"p_winner":0.6935,
                 "confidence":null,"conversions":96},
                "challenger":{"n":110,"z":-0.505,"note":null,"delta":-0.027273,"value":0.772727,"p_winner":0.3065,
                 "confidence":null,"conversions":85}},
               "correctness_score":{
                "champion":{"n":400,"z":null,"mean":4.4,"note":null,"delta":null,"value":4.4,"stddev":0.7,
                 "p_winner":0.9676,"confidence":null},
                "challenger":{"n":380,"z":-1.854,"mean":4.3,"note":null,"delta":-0.1,"value":4.3,"stddev":0.8,
                 "p_winner":0.0324,"confidence":0.9}},
               "correctness_pass_rate":{
                "champion":{"n":400,"z":null,"note":null,"delta":null,"value":0.88,"p_winner":0.7879,
                 "confidence":null,"conversions":352},
                "challenger":{"n":380,"z":-0.81,"note":null,"delta":-0.019474,"value":0.860526,"p_winner":0.2121,
                 "confidence":null,"conversions":327}}}},
             "revisions":[],"started_at":"2026-12-04T14:02:30Z","status":"running","verdict":"equivalent",
             "workload_id":null}
            """;

    private final FakeServer api = new FakeServer();

    @AfterEach
    void close() {
        api.close();
    }

    private ExperimentService service() {
        return new ExperimentService(ServiceConfig.builder().apiKey(TestSupport.API_KEY).baseUrl(api.baseUrl()).build());
    }

    private static ObjectNode evaluated() {
        return (ObjectNode) TestSupport.json(EVALUATED);
    }

    private ExperimentDetail get(ObjectNode body) {
        api.on("/api/v2/experiments/", FakeServer.json(200, body.toString()));
        ExperimentDetail detail = service().getExperiment("yepkmpms9kgv");
        assertEquals("/api/v2/experiments/yepkmpms9kgv", api.take().target());
        return detail;
    }

    @Test
    void listSendsTheFiltersAndReadsSummariesAndPagination() {
        ObjectNode summary = evaluated();
        summary.remove(List.of("result", "revisions"));
        api.on("/api/v2/experiments", FakeServer.json(200, "[" + summary + "]",
                Map.of("X-Page", "2", "X-Per-Page", "1", "X-Total-Count", "3", "X-Total-Pages", "3")));

        Page<ExperimentSummary> page = service().listExperiments(ListExperimentsParams.builder().status("running")
                .origin("api").kind("custom").workloadId("w1").page(2).per(1).build());

        FakeServer.Received request = api.take();
        assertEquals("/api/v2/experiments?status=running&origin=api&kind=custom&workload_id=w1&page=2&per=1",
                request.target());
        assertEquals(TestSupport.API_KEY, request.header("X-API-Key"));
        assertEquals(2, page.pagination().currentPage());
        assertEquals(3, page.pagination().totalCount());
        assertTrue(page.pagination().hasNextPage());
        ExperimentSummary experiment = page.items().get(0);
        assertEquals("yepkmpms9kgv", experiment.id());
        assertEquals("TicketTriage#call/haiku_is_enough", experiment.key());
        assertEquals("Haiku triages as well as Sonnet, for less.", experiment.hypothesis());
        assertEquals("custom", experiment.kind());
        assertEquals("correctness_pass_rate", experiment.primaryMetric());
        assertEquals("2026-12-04T14:02:30Z", experiment.startedAt());
        assertNull(experiment.endedAt());
        assertNull(experiment.workloadId());
        assertEquals("equivalent", experiment.verdict());
        assertEquals("challenger", experiment.recommendedArmKey());
        assertEquals(Map.of(), experiment.additionalProperties());

        ExperimentArm champion = experiment.arms().get(0);
        assertEquals(new ExperimentArm("champion", "Sonnet", "champion", "template", "3ld1kyvcz94w", null, Map.of()), champion);
        ExperimentArm challenger = experiment.arms().get(1);
        assertEquals("metadata_tag", challenger.armType());
        assertNull(challenger.templateId());
        assertEquals("challenger", challenger.declared().path("experiment").path("arm").asText());
    }

    @Test
    void listWithoutParamsSendsNoQuery() {
        api.on("/api/v2/experiments", FakeServer.json(200, "[]"));
        Page<ExperimentSummary> page = service().listExperiments(null);
        assertEquals("/api/v2/experiments", api.take().target());
        assertTrue(page.items().isEmpty());
    }

    @Test
    void getReturnsTheEvaluationWithEachMetricScoredPerArm() {
        ExperimentDetail detail = get(evaluated());

        assertEquals("yepkmpms9kgv", detail.summary().id());
        assertEquals(List.of(), detail.revisions());
        ExperimentResult result = detail.result();
        assertTrue(result.isEvaluated());
        assertEquals(new ExperimentWindow("2026-12-04T14:02:30Z", "2026-12-09T14:02:31Z", Map.of()), result.window().orElseThrow());
        assertEquals(Map.of(), result.additionalProperties());

        ExperimentResultMetrics metrics = result.metrics().orElseThrow();
        assertEquals(Map.of(), metrics.additionalProperties());
        for (Map<String, ?> arms : List.of(metrics.correctnessPassRate(), metrics.feedback(), metrics.failures(),
                metrics.correctnessScore(), metrics.cost(), metrics.latency())) {
            assertEquals(List.of("champion", "challenger"), List.copyOf(arms.keySet()));
        }

        ExperimentRateScore passRate = metrics.correctnessPassRate().get("champion");
        assertEquals(new ExperimentRateScore(400, 352, 0.88, null, null, null, 0.7879, null, Map.of()), passRate);
        assertEquals(new ExperimentRateScore(380, 327, 0.860526, -0.019474, -0.81, null, 0.2121, null, Map.of()),
                metrics.correctnessPassRate().get("challenger"));
        assertEquals(96, metrics.feedback().get("champion").conversions());
        assertEquals(5, metrics.failures().get("challenger").conversions());

        ExperimentAverageScore cost = metrics.cost().get("challenger");
        assertEquals(new ExperimentAverageScore(375, 0.0009, 0.0003, 0.0009, -0.0033, -57.35, 0.99, 1.0, null, Map.of()),
                cost);
        assertEquals(0.9, metrics.correctnessScore().get("challenger").confidence());
        assertEquals(420.0, metrics.latency().get("champion").stddev());
        assertNull(metrics.latency().get("champion").delta());
    }

    @Test
    void anEmptyResultMeansNotEvaluatedYet() {
        ObjectNode body = evaluated();
        body.putObject("result");
        ExperimentResult result = get(body).result();
        assertFalse(result.isEvaluated());
        assertTrue(result.window().isEmpty());
        assertTrue(result.metrics().isEmpty());
        assertEquals(ExperimentResult.NOT_EVALUATED, result);
    }

    @Test
    void keepsFieldsTheDefinitionDoesNotDeclareAtEveryLevel() {
        ObjectNode body = evaluated();
        body.putObject("assessment").put("opinion", "keep_running");
        ((ObjectNode) body.get("arms").get(1)).put("traffic_percent", 20);
        body.putArray("revisions").addObject().put("fingerprint", "3f9a1c2b4d5e").put("status", "running")
                .put("sent_by", "squishling 0.9");
        ObjectNode result = (ObjectNode) body.get("result");
        result.putArray("checks").addObject().put("name", "sample_ratio").put("ok", true);
        ((ObjectNode) result.get("window")).put("timezone", "UTC");
        ObjectNode metrics = (ObjectNode) result.get("metrics");
        ((ObjectNode) metrics.get("cost").get("champion")).putArray("interval").add(0.0041).add(0.0043);
        metrics.putObject("agreement_rate").putObject("challenger").put("n", 12).put("value", 0.75);

        ExperimentDetail detail = get(body);

        assertEquals(Set.of("assessment"), detail.summary().additionalProperties().keySet());
        assertEquals("keep_running", detail.summary().additionalProperties().get("assessment").path("opinion").asText());
        assertEquals(Map.of(), detail.summary().arms().get(0).additionalProperties());
        assertEquals(20, detail.summary().arms().get(1).additionalProperties().get("traffic_percent").intValue());
        assertEquals("squishling 0.9", detail.revisions().get(0).additionalProperties().get("sent_by").asText());
        assertEquals(result.get("checks"), detail.result().additionalProperties().get("checks"));
        assertEquals("UTC", detail.result().window().orElseThrow().additionalProperties().get("timezone").asText());
        ExperimentResultMetrics parsed = detail.result().metrics().orElseThrow();
        ArrayNode interval = (ArrayNode) parsed.cost().get("champion").additionalProperties().get("interval");
        assertEquals(0.0041, interval.get(0).doubleValue());
        assertEquals(0.75, parsed.additionalProperties().get("agreement_rate").path("challenger").path("value").doubleValue());
        assertEquals(394, parsed.cost().get("champion").n());
    }

    @Test
    void doesNotRejectEnumValuesItDoesNotKnow() {
        ObjectNode body = evaluated();
        body.putNull("kind");
        body.put("primary_metric", "agreement_rate");
        body.put("verdict", "promote");
        ((ObjectNode) body.get("arms").get(0)).putNull("arm_type");
        body.putObject("result").putObject("window").put("from", "2026-11-24T19:52:05Z").put("to", "2026-12-08T19:52:06Z");
        body.putArray("revisions").addObject().put("fingerprint", "3f9a1c2b4d5e").put("status", "paused")
                .put("traffic_percent", 20).put("registered_at", "2026-12-01T09:14:02Z").putNull("ended_at");

        ExperimentDetail detail = get(body);

        assertNull(detail.summary().kind());
        assertEquals("agreement_rate", detail.summary().primaryMetric());
        assertEquals("promote", detail.summary().verdict());
        assertNull(detail.summary().arms().get(0).armType());
        assertTrue(detail.result().window().isPresent());
        assertTrue(detail.result().metrics().isEmpty());
        assertEquals(List.of(new ExperimentRevision("3f9a1c2b4d5e", "paused", 20.0, "2026-12-01T09:14:02Z", null, Map.of())),
                detail.revisions());
    }

    @Test
    void rejectsABlankIdBeforeSending() {
        for (String id : new String[] {null, "", "  ", ".", ".."}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> service().getExperiment(id));
            assertEquals("getExperiment: id must be a non-empty string", e.getMessage());
        }
        assertNull(api.poll(Duration.ofMillis(100)));
    }

    @Test
    void encodesTheId() {
        api.on("/api/v2/experiments/", FakeServer.json(200, evaluated().toString()));
        service().getExperiment("a/b c");
        assertEquals("/api/v2/experiments/a%2Fb%20c", api.take().path());
    }

    @Test
    void surfacesNonSuccessStatuses() {
        api.on("/api/v2/experiments/", FakeServer.json(404,
                "{\"errors\":{\"experiment\":[\"Couldn't locate the Experiment record\"]}}"));
        assertEquals(404, assertThrows(CoolhandHttpException.class, () -> service().getExperiment("nope")).status());
        api.on("/api/v2/experiments", FakeServer.json(422,
                "{\"errors\":{\"status\":[\"must be one of: running, concluded, cancelled\"]}}"));
        CoolhandHttpException e = assertThrows(CoolhandHttpException.class,
                () -> service().listExperiments(ListExperimentsParams.builder().status("paused").build()));
        assertEquals(422, e.status());
        assertTrue(e.getMessage().contains("must be one of"));
        api.on("/api/v2/experiments", FakeServer.json(401, "{\"error\":\"Invalid API key\"}"));
        assertEquals(401, assertThrows(CoolhandHttpException.class, () -> service().listExperiments(null)).status());
    }

    @Test
    void rejectsAScoreThatBreaksTheDefinition() {
        ObjectNode body = evaluated();
        ((ObjectNode) body.at("/result/metrics/feedback/champion")).remove("conversions");
        CoolhandException missing = assertThrows(CoolhandException.class, () -> get(body));
        assertEquals("Experiment score feedback/champion response is missing the integer \"conversions\"",
                missing.getMessage());

        ObjectNode nullN = evaluated();
        ((ObjectNode) nullN.at("/result/metrics/feedback/champion")).putNull("n");
        CoolhandException nullInteger = assertThrows(CoolhandException.class, () -> get(nullN));
        assertEquals("Experiment score feedback/champion response is missing the integer \"n\"", nullInteger.getMessage());

        ObjectNode wrongType = evaluated();
        ((ObjectNode) wrongType.at("/result/metrics/cost/champion")).put("mean", "cheap");
        CoolhandException nonNumeric = assertThrows(CoolhandException.class, () -> get(wrongType));
        assertEquals("Experiment score cost/champion response has a non-numeric \"mean\"", nonNumeric.getMessage());
    }

    @Test
    void rejectsANonIntegerN() {
        ObjectNode body = evaluated();
        ((ObjectNode) body.at("/result/metrics/cost/champion")).put("n", 394.5);
        CoolhandException e = assertThrows(CoolhandException.class, () -> get(body));
        assertEquals("Experiment score cost/champion response has a non-integer \"n\"", e.getMessage());
    }

    @Test
    void rejectsAListBodyThatIsNotAnArray() {
        api.on("/api/v2/experiments", FakeServer.json(200, "{\"experiments\":[]}"));
        CoolhandException e = assertThrows(CoolhandException.class, () -> service().listExperiments(null));
        assertEquals("Experiment response was not a JSON array", e.getMessage());
    }

    @Test
    void rejectsAListElementThatIsNotAnObject() {
        api.on("/api/v2/experiments", FakeServer.json(200, "[\"yepkmpms9kgv\"]"));
        CoolhandException e = assertThrows(CoolhandException.class, () -> service().listExperiments(null));
        assertEquals("Experiment response was not a JSON object", e.getMessage());
    }

    @Test
    void rejectsArmsOrRevisionsThatAreNotArrays() {
        ObjectNode arms = evaluated();
        arms.putObject("arms");
        assertEquals("Experiment response has a non-array \"arms\"",
                assertThrows(CoolhandException.class, () -> get(arms)).getMessage());

        ObjectNode revisions = evaluated();
        revisions.put("revisions", "none");
        assertEquals("Experiment response has a non-array \"revisions\"",
                assertThrows(CoolhandException.class, () -> get(revisions)).getMessage());
    }

    @Test
    void rejectsAKnownMetricThatIsNotAnObject() {
        ObjectNode body = evaluated();
        ((ObjectNode) body.at("/result/metrics")).putArray("cost");
        assertEquals("Experiment metric \"cost\" response was not a JSON object",
                assertThrows(CoolhandException.class, () -> get(body)).getMessage());
    }

    @Test
    void rejectsAResultThatIsNotAnObject() {
        ObjectNode body = evaluated();
        body.putArray("result");
        assertEquals("Experiment result response was not a JSON object",
                assertThrows(CoolhandException.class, () -> get(body)).getMessage());
    }

    @Test
    void aNullOrMissingResultMeansNotEvaluatedYet() {
        ObjectNode nullResult = evaluated();
        nullResult.putNull("result");
        assertEquals(ExperimentResult.NOT_EVALUATED, get(nullResult).result());

        ObjectNode missing = evaluated();
        missing.remove("result");
        assertEquals(ExperimentResult.NOT_EVALUATED, get(missing).result());
    }

    @Test
    void rejectsNestedValuesThatAreNotObjects() {
        ObjectNode score = evaluated();
        ((ObjectNode) score.at("/result/metrics/cost")).put("champion", 5);
        assertEquals("Experiment score cost/champion response was not a JSON object",
                assertThrows(CoolhandException.class, () -> get(score)).getMessage());

        ObjectNode arm = evaluated();
        ((ArrayNode) arm.get("arms")).set(0, "champion");
        assertEquals("Experiment arm response was not a JSON object",
                assertThrows(CoolhandException.class, () -> get(arm)).getMessage());

        ObjectNode window = evaluated();
        ((ObjectNode) window.get("result")).put("window", "last 5 days");
        assertEquals("Experiment window response was not a JSON object",
                assertThrows(CoolhandException.class, () -> get(window)).getMessage());

        ObjectNode revision = evaluated();
        revision.putArray("revisions").add("3f9a1c2b4d5e");
        assertEquals("Experiment revision response was not a JSON object",
                assertThrows(CoolhandException.class, () -> get(revision)).getMessage());
    }

    @Test
    void rejectsANonNumericRevisionTrafficPercent() {
        ObjectNode body = evaluated();
        body.putArray("revisions").addObject().put("fingerprint", "3f9a1c2b4d5e").put("traffic_percent", "twenty");
        assertEquals("Experiment revision response has a non-numeric \"traffic_percent\"",
                assertThrows(CoolhandException.class, () -> get(body)).getMessage());
    }

    @Test
    void absentArmsAndRevisionsAreEmpty() {
        ObjectNode body = evaluated();
        body.remove(List.of("arms", "revisions"));
        ExperimentDetail detail = get(body);
        assertEquals(List.of(), detail.summary().arms());
        assertEquals(List.of(), detail.revisions());
    }

    @Test
    void readsADeclaredStringFieldGivenANumberOrAnObjectAsItsJsonText() {
        ObjectNode body = evaluated();
        body.put("workload_id", 42);
        body.putObject("verdict").put("winner", "challenger");
        ExperimentSummary summary = get(body).summary();
        assertEquals("42", summary.workloadId());
        assertEquals("{\"winner\":\"challenger\"}", summary.verdict());
    }
}
