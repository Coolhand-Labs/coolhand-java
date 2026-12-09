package com.coolhandlabs.coolhand.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.coolhandlabs.coolhand.Coolhand;
import com.coolhandlabs.coolhand.CoolhandException;
import com.coolhandlabs.coolhand.CoolhandHttpException;
import com.coolhandlabs.coolhand.CoolhandOptions;
import com.coolhandlabs.coolhand.model.ApprenticeComparison;
import com.coolhandlabs.coolhand.model.ApprenticeComparison.Category;
import com.coolhandlabs.coolhand.model.ApprenticeComparison.Evidence;
import com.coolhandlabs.coolhand.model.ApprenticeComparison.Verdict;
import com.coolhandlabs.coolhand.model.ApprenticeComparisonParams;
import com.coolhandlabs.coolhand.support.FakeServer;
import com.coolhandlabs.coolhand.support.TestSupport;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ApprenticeComparisonServiceTest {
    private static final String BODY = """
            {"summary":{"answer_key":"template_id","window":{"from":"2026-11-09T00:00:00Z","to":"2026-12-09T00:00:00Z"},
            "calls":4,"calls_without_answer_key":1,"agreement_rate":0.5,"disagreements":2,"label_coverage":null,
            "truncated":false,"counts":{"both_right":1,"apprentice_right":1,"unresolved_disagreement":1},
            "comparison":{"apprentice_right":1,"champion_right":0,"legacy_apprentice_right":0,"decisive":1,
            "min_decisive":5,"p_value":1.0,"verdict":"insufficient_data"},
            "by_champion_answer":{"abc":{"calls":2}},"by_apprentice_confidence":{}},
            "examples":[
            {"log_id":"l1","call_id":"c1","created_at":"2026-12-01T10:00:00Z","category":"apprentice_right","agree":false,
            "apprentice_answer":"a","champion_answer":"b","apprentice_confidence":0.9,"human_answer":"a",
            "evidence":"structured","human_feedback_id":"f1"},
            {"log_id":"l2","call_id":"c2","created_at":"2026-12-02T10:00:00Z","category":"agreement_unlabelled","agree":true,
            "apprentice_answer":null,"champion_answer":null,"apprentice_confidence":null,"human_answer":null,
            "evidence":null,"human_feedback_id":null}]}
            """;

    private final FakeServer api = new FakeServer();

    @AfterEach
    void close() {
        api.close();
    }

    private ApprenticeComparisonService service() {
        return new ApprenticeComparisonService(
                ServiceConfig.builder().apiKey(TestSupport.API_KEY).baseUrl(api.baseUrl()).build());
    }

    @Test
    void parsesTheSummaryAndExamples() {
        api.on("/api/v2/apprentice_comparisons", FakeServer.json(200, BODY));

        ApprenticeComparison result = service().getApprenticeComparison(null);

        FakeServer.Received request = api.take();
        assertEquals("GET", request.method());
        assertEquals("/api/v2/apprentice_comparisons", request.target());
        assertEquals(TestSupport.API_KEY, request.header("X-API-Key"));
        ApprenticeComparison.Summary summary = result.summary();
        assertEquals("template_id", summary.answerKey());
        assertEquals("2026-11-09T00:00:00Z", summary.window().from());
        assertEquals(4, summary.calls());
        assertEquals(1, summary.callsWithoutAnswerKey());
        assertEquals(0.5, summary.agreementRate());
        assertNull(summary.labelCoverage());
        assertFalse(summary.truncated());
        assertEquals(Map.of("both_right", 1L, "apprentice_right", 1L, "unresolved_disagreement", 1L), summary.counts());
        assertEquals(Verdict.INSUFFICIENT_DATA, summary.comparison().verdict());
        assertEquals(5, summary.comparison().minDecisive());
        assertEquals(1.0, summary.comparison().pValue());
        assertEquals(2, summary.byChampionAnswer().path("abc").path("calls").asInt());
        assertTrue(summary.byApprenticeConfidence().isObject());

        assertEquals(2, result.examples().size());
        ApprenticeComparison.Example labelled = result.examples().get(0);
        assertEquals("l1", labelled.logId());
        assertEquals(Category.APPRENTICE_RIGHT, labelled.category());
        assertFalse(labelled.agree());
        assertEquals(0.9, labelled.apprenticeConfidence());
        assertEquals(Evidence.STRUCTURED, labelled.evidence());
        assertEquals("f1", labelled.humanFeedbackId());
        ApprenticeComparison.Example unlabelled = result.examples().get(1);
        assertEquals(Category.AGREEMENT_UNLABELLED, unlabelled.category());
        assertNull(unlabelled.apprenticeAnswer());
        assertNull(unlabelled.apprenticeConfidence());
        assertNull(unlabelled.evidence());
    }

    @Test
    void sendsOnlyTheOptionsThatAreSetAndPerOnTheWire() {
        api.on("/api/v2/apprentice_comparisons", FakeServer.json(200, BODY));
        ApprenticeComparisonParams params = ApprenticeComparisonParams.builder().workloadId("wkl")
                .since(Instant.parse("2026-11-01T00:00:00Z")).until("2026-12-01T00:00:00+02:00")
                .category(Category.UNRESOLVED_DISAGREEMENT).answerKey("template_id").page(2).per(50).build();

        service().getApprenticeComparison(params);

        assertEquals("/api/v2/apprentice_comparisons?workload_id=wkl&since=2026-11-01T00%3A00%3A00.000Z"
                + "&until=2026-12-01T00%3A00%3A00%2B02%3A00&category=unresolved_disagreement&answer_key=template_id"
                + "&page=2&per=50", api.take().target());

        service().getApprenticeComparison(ApprenticeComparisonParams.builder().category("bogus").build());
        assertEquals("/api/v2/apprentice_comparisons?category=bogus", api.take().target());
        service().getApprenticeComparison(ApprenticeComparisonParams.builder().per(5).build());
        assertEquals("/api/v2/apprentice_comparisons?per=5", api.take().target());
    }

    @Test
    void readsPaginationFromTheHeaders() {
        api.on("/api/v2/apprentice_comparisons", FakeServer.json(200, BODY,
                Map.of("X-Page", "2", "X-Per-Page", "2", "X-Total-Count", "5", "X-Total-Pages", "3")));

        var pagination = service().getApprenticeComparison(null).pagination();

        assertEquals(2, pagination.currentPage());
        assertEquals(2, pagination.perPage());
        assertEquals(5, pagination.totalCount());
        assertEquals(3, pagination.totalPages());
        assertTrue(pagination.hasNextPage());
        assertTrue(pagination.hasPrevPage());
    }

    @Test
    void aWindowWithNoCallsIsANormalResult() {
        api.on("/api/v2/apprentice_comparisons", FakeServer.json(200, """
                {"summary":{"answer_key":null,"window":{"from":"2020-01-01T00:00:00Z","to":"2020-01-02T00:00:00Z"},
                "calls":0,"calls_without_answer_key":0,"agreement_rate":null,"disagreements":0,"label_coverage":null,
                "truncated":false,"counts":{},"comparison":{"apprentice_right":0,"champion_right":0,
                "legacy_apprentice_right":0,"decisive":0,"min_decisive":5,"p_value":1.0,"verdict":"insufficient_data"},
                "by_champion_answer":{},"by_apprentice_confidence":{}},"examples":[]}
                """, Map.of("X-Page", "1", "X-Per-Page", "25", "X-Total-Count", "0", "X-Total-Pages", "0")));

        ApprenticeComparison result = service().getApprenticeComparison(null);

        assertEquals(0, result.summary().calls());
        assertNull(result.summary().answerKey());
        assertNull(result.summary().agreementRate());
        assertTrue(result.examples().isEmpty());
        assertEquals(0, result.pagination().totalCount());
        assertFalse(result.pagination().hasNextPage());
    }

    @Test
    void nonSuccessStatusesThrowWithTheStatusAndTheKeyMasked() {
        ApprenticeComparisonService s = service();
        for (int status : new int[] {401, 422, 504}) {
            api.on("/api/v2/apprentice_comparisons", FakeServer.json(status,
                    "{\"errors\":{\"system\":[\"bad " + TestSupport.API_KEY + "\"]}}"));
            CoolhandHttpException e = assertThrows(CoolhandHttpException.class, () -> s.getApprenticeComparison(null));
            assertEquals(status, e.status());
            assertTrue(e.getMessage().contains("Apprentice comparison request failed (" + status + ")"));
            assertFalse(e.getMessage().contains(TestSupport.API_KEY));
            assertTrue(e.getMessage().contains("[redacted]"));
        }
    }

    @Test
    void aBodyThatIsNotShapedLikeTheDefinitionIsRejected() {
        ApprenticeComparisonService s = service();
        api.on("/api/v2/apprentice_comparisons", FakeServer.json(200, "{\"summary\":{},\"examples\":[]}"));
        assertThrows(CoolhandException.class, () -> s.getApprenticeComparison(null));
        api.on("/api/v2/apprentice_comparisons", FakeServer.json(200, BODY.replace("\"apprentice_right\",\"agree\"", "\"nope\",\"agree\"")));
        assertTrue(assertThrows(CoolhandException.class, () -> s.getApprenticeComparison(null)).getMessage()
                .contains("examples[].category"));
        api.on("/api/v2/apprentice_comparisons", FakeServer.json(200, "[]"));
        assertThrows(CoolhandException.class, () -> s.getApprenticeComparison(null));
    }

    @Test
    void invalidBoundsAreRejectedBeforeAnyRequest() {
        assertThrows(IllegalArgumentException.class,
                () -> new ApprenticeComparisonParams(null, 5, null, null, null, null, null));
        assertNull(api.poll(java.time.Duration.ofMillis(100)));
    }

    @Test
    void isReachableFromTheFacade() {
        api.on("/api/v2/apprentice_comparisons", FakeServer.json(200, BODY));
        try (Coolhand coolhand = new Coolhand(CoolhandOptions.builder().apiKey(TestSupport.API_KEY)
                .baseUrl(api.baseUrl()).silent(true).build())) {
            assertEquals(4, coolhand.getApprenticeComparison().summary().calls());
            assertEquals("/api/v2/apprentice_comparisons", api.take().target());
            coolhand.getApprenticeComparison(ApprenticeComparisonParams.builder().per(1).build());
            assertEquals("/api/v2/apprentice_comparisons?per=1", api.take().target());
        }
    }
}
