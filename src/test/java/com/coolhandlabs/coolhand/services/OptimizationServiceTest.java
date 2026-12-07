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
import com.coolhandlabs.coolhand.model.ListOptimizationsParams;
import com.coolhandlabs.coolhand.model.Optimization;
import com.coolhandlabs.coolhand.model.OptimizationDetail;
import com.coolhandlabs.coolhand.model.Page;
import com.coolhandlabs.coolhand.support.FakeServer;
import com.coolhandlabs.coolhand.support.TestSupport;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class OptimizationServiceTest {
    private static final String PROPOSED = """
            {"id":"opt1","title":"Shorten the prompt","status":"proposed","optimization_type":"improvement",
             "category":null,"complexity":"low_complexity","impact":"high_impact","client_name":"Acme",
             "template_id":null,"template_name":null,"workload_name":"Support","created_at":"2026-12-01T10:00:00Z"}""";

    private static final String COMPLETED = """
            {"id":"opt2","title":"Switch model","status":"completed","optimization_type":"suggestion",
             "category":"cost_reduction","complexity":"medium_complexity","impact":"medium_impact","client_name":"Acme",
             "template_id":"t1","template_name":"Triage","workload_name":"Support","created_at":"2026-11-01T10:00:00Z",
             "completion_source":"merged_change_suggestion","completed_at":"2026-12-02T09:30:00Z",
             "completed_by":{"name":"Ada","type":"user"},"completion_note":"done","work_item_url":"https://x/1",
             "pr_number":42,"pr_url":"https://github.com/o/r/pull/42"}""";

    private static final String DISMISSED = """
            {"id":"opt3","title":"Drop retries","status":"dismissed","optimization_type":"setup","category":"maintenance",
             "complexity":null,"impact":null,"client_name":null,"template_id":"t1","template_name":"Triage",
             "workload_name":null,"created_at":"2026-10-01T10:00:00Z","dismissed_at":"2026-10-05T08:00:00Z",
             "dismissed_by":{"name":"Coolhand","type":"coolhand"},"dismissal_explanation":"covered elsewhere",
             "reason_code":"already_done","reopen_explanation":"again","reopened_at":"2026-10-06T08:00:00Z",
             "optimization_thesis":"retries are free",
             "warnings":[{"kind":"cross_workload_link","message":"m","created_at":"2026-10-02T00:00:00Z","reason":"r",
                          "feedback_ids":["f1"],"feedback_workload_ids":["w1","w2"]},
                         {"kind":"pr_closed_unmerged","message":"m2","created_at":"2026-10-03T00:00:00Z",
                          "pr_url":"https://github.com/o/r/pull/9"},
                         {"kind":"future_kind","message":"m3","created_at":"2026-10-04T00:00:00Z"}],
             "assignment":{"assigned_to":{"name":"Bo","type":"user"},"assigned_at":"2026-10-04T00:00:00Z","days_ago":3,
                           "stale":false,"work_item_url":"https://x/2"}}""";

    private final FakeServer api = new FakeServer();

    @AfterEach
    void close() {
        api.close();
    }

    private OptimizationService service() {
        return new OptimizationService(ServiceConfig.builder().apiKey(TestSupport.API_KEY).baseUrl(api.baseUrl()).build());
    }

    @Test
    void listParsesAlwaysPresentFieldsAndLeavesOptionalOnesAbsent() {
        api.on("/api/v2/optimizations", FakeServer.json(200, "[" + PROPOSED + "]"));
        Optimization o = service().listOptimizations(null).items().get(0);

        assertEquals("opt1", o.id());
        assertEquals("Shorten the prompt", o.title());
        assertEquals("proposed", o.status());
        assertEquals("improvement", o.optimizationType());
        assertNull(o.category());
        assertEquals("low_complexity", o.complexity());
        assertEquals("high_impact", o.impact());
        assertEquals("Acme", o.clientName());
        assertNull(o.templateId());
        assertNull(o.templateName());
        assertEquals("Support", o.workloadName());
        assertEquals("2026-12-01T10:00:00Z", o.createdAt());

        assertTrue(o.optimizationThesis().isEmpty());
        assertTrue(o.dismissalExplanation().isEmpty());
        assertTrue(o.reasonCode().isEmpty());
        assertTrue(o.dismissedBy().isEmpty());
        assertTrue(o.dismissedAt().isEmpty());
        assertTrue(o.reopenExplanation().isEmpty());
        assertTrue(o.reopenedAt().isEmpty());
        assertTrue(o.warnings().isEmpty());
        assertTrue(o.prNumber().isEmpty());
        assertTrue(o.prUrl().isEmpty());
        assertTrue(o.assignment().isEmpty());
        assertTrue(o.workItemUrl().isEmpty());
        assertTrue(o.completionNote().isEmpty());
        assertTrue(o.completedBy().isEmpty());
        assertTrue(o.completionSource().isEmpty());
        assertTrue(o.completedAt().isEmpty());
        assertFalse(o.raw().has("completion_source"));
    }

    @Test
    void completedOptimizationCarriesSourceAndCompletionTime() {
        api.on("/api/v2/optimizations", FakeServer.json(200, "[" + COMPLETED + "]"));
        Optimization o = service().listOptimizations(null).items().get(0);

        assertEquals("merged_change_suggestion", o.completionSource().orElseThrow());
        assertEquals("2026-12-02T09:30:00Z", o.completedAt().orElseThrow());
        assertEquals("Ada", o.completedBy().orElseThrow().name());
        assertEquals("user", o.completedBy().orElseThrow().type());
        assertEquals("done", o.completionNote().orElseThrow());
        assertEquals("https://x/1", o.workItemUrl().orElseThrow());
        assertEquals(42, o.prNumber().orElseThrow());
        assertEquals("https://github.com/o/r/pull/42", o.prUrl().orElseThrow());
        assertTrue(o.dismissedAt().isEmpty());
    }

    @Test
    void dismissedOptimizationCarriesDismissalDetailWarningsAndAssignment() {
        api.on("/api/v2/optimizations", FakeServer.json(200, "[" + DISMISSED + "]"));
        Optimization o = service().listOptimizations(null).items().get(0);

        assertEquals("2026-10-05T08:00:00Z", o.dismissedAt().orElseThrow());
        assertEquals("coolhand", o.dismissedBy().orElseThrow().type());
        assertEquals("covered elsewhere", o.dismissalExplanation().orElseThrow());
        assertEquals("already_done", o.reasonCode().orElseThrow());
        assertEquals("again", o.reopenExplanation().orElseThrow());
        assertEquals("2026-10-06T08:00:00Z", o.reopenedAt().orElseThrow());
        assertEquals("retries are free", o.optimizationThesis().orElseThrow());
        assertTrue(o.completionSource().isEmpty());
        assertTrue(o.completedAt().isEmpty());
        assertNull(o.complexity());
        assertNull(o.impact());

        var warnings = o.warnings().orElseThrow();
        assertEquals(3, warnings.size());
        assertEquals("cross_workload_link", warnings.get(0).kind());
        assertEquals("r", warnings.get(0).reason().orElseThrow());
        assertEquals(List.of("f1"), warnings.get(0).feedbackIds().orElseThrow());
        assertEquals(List.of("w1", "w2"), warnings.get(0).feedbackWorkloadIds().orElseThrow());
        assertTrue(warnings.get(0).prUrl().isEmpty());
        assertEquals("https://github.com/o/r/pull/9", warnings.get(1).prUrl().orElseThrow());
        assertTrue(warnings.get(1).reason().isEmpty());
        assertEquals("future_kind", warnings.get(2).kind());
        assertTrue(warnings.get(2).feedbackIds().isEmpty());

        var assignment = o.assignment().orElseThrow();
        assertEquals("Bo", assignment.assignedTo().name());
        assertEquals("2026-10-04T00:00:00Z", assignment.assignedAt());
        assertEquals(3, assignment.daysAgo());
        assertEquals(false, assignment.stale());
        assertEquals("https://x/2", assignment.workItemUrl().orElseThrow());
    }

    @Test
    void listParsesPaginationFromHeaders() {
        api.on("/api/v2/optimizations", FakeServer.json(200, "[" + PROPOSED + "]",
                Map.of("X-Page", "2", "X-Per-Page", "1", "X-Total-Count", "3", "X-Total-Pages", "3")));
        Page<Optimization> page = service().listOptimizations(ListOptimizationsParams.builder().page(2).per(1).build());

        assertEquals(2, page.pagination().currentPage());
        assertEquals(1, page.pagination().perPage());
        assertEquals(3, page.pagination().totalCount());
        assertEquals(3, page.pagination().totalPages());
        assertTrue(page.pagination().hasNextPage());
        assertTrue(page.pagination().hasPrevPage());
    }

    @Test
    void listSendsFiltersAsQueryParamsAndPerNeverPerPage() {
        api.on("/api/v2/optimizations", FakeServer.json(200, "[]"));
        service().listOptimizations(ListOptimizationsParams.builder().status("completed").optimizationType("improvement")
                .category("cost_reduction").templateId("t1").workloadId("w1").optimizationId("o1").search("a b")
                .daysBack(30).sortBy("created_at_desc").page(2).per(50).build());

        FakeServer.Received r = api.take();
        assertEquals("GET", r.method());
        assertEquals("/api/v2/optimizations?status=completed&optimization_type=improvement&category=cost_reduction"
                + "&template_id=t1&workload_id=w1&optimization_id=o1&search=a+b&days_back=30&sort_by=created_at_desc"
                + "&page=2&per=50", r.target());
        assertFalse(r.target().contains("per_page"));
        assertFalse(r.target().contains("client_id"));
        assertEquals(TestSupport.API_KEY, r.header("X-API-Key"));
    }

    @Test
    void listWithoutFiltersSendsNoQuery() {
        api.on("/api/v2/optimizations", FakeServer.json(200, "[]"));
        Page<Optimization> page = service().listOptimizations(ListOptimizationsParams.NONE);
        assertEquals("/api/v2/optimizations", api.take().target());
        assertTrue(page.items().isEmpty());
        assertEquals(0, page.pagination().totalCount());
    }

    @Test
    void getReturnsAgentInstructionsOnlyWhenTheServerSendsThem() {
        api.on("/api/v2/optimizations/", FakeServer.json(200, PROPOSED.replace("\"created_at\"",
                "\"agent_instructions\":\"# Do this\",\"created_at\"")));
        OptimizationDetail proposed = service().getOptimization("opt1");
        assertEquals("/api/v2/optimizations/opt1", api.take().target());
        assertEquals("# Do this", proposed.agentInstructions().orElseThrow());
        assertEquals("opt1", proposed.optimization().id());

        api.on("/api/v2/optimizations/", FakeServer.json(200, COMPLETED));
        OptimizationDetail completed = service().getOptimization("opt2");
        assertTrue(completed.agentInstructions().isEmpty());
        assertEquals("merged_change_suggestion", completed.optimization().completionSource().orElseThrow());
    }

    @Test
    void anExplicitNullOrWrongTypedOptionalFieldReadsAsAbsentNotDefaulted() {
        api.on("/api/v2/optimizations", FakeServer.json(200, "[" + PROPOSED
                .replace("\"created_at\"", "\"pr_number\":\"42\",\"completion_source\":null,\"dismissed_at\":null,\"created_at\"") + "]"));
        Optimization o = service().listOptimizations(null).items().get(0);

        assertTrue(o.prNumber().isEmpty());
        assertTrue(o.completionSource().isEmpty());
        assertTrue(o.dismissedAt().isEmpty());
    }

    @Test
    void listItemsWithAbsentOptionalsKeepThemAbsentInGetToo() {
        api.on("/api/v2/optimizations/", FakeServer.json(200, PROPOSED));
        OptimizationDetail d = service().getOptimization("opt1");
        assertTrue(d.optimization().completionSource().isEmpty());
        assertTrue(d.optimization().completedAt().isEmpty());
        assertTrue(d.optimization().dismissedAt().isEmpty());
        assertTrue(d.agentInstructions().isEmpty());
    }

    @Test
    void getRejectsBlankAndDotSegmentIdsBeforeAnyRequest() {
        OptimizationService s = service();
        for (String bad : new String[] {null, "", "  ", ".", ".."}) {
            assertThrows(IllegalArgumentException.class, () -> s.getOptimization(bad));
        }
        assertNull(api.poll(Duration.ofMillis(200)));
    }

    @Test
    void getPercentEncodesTheIdAsOnePathSegment() {
        api.on("/api/v2/optimizations/", FakeServer.json(200, PROPOSED));
        service().getOptimization("a/b?c");
        assertEquals("/api/v2/optimizations/a%2Fb%3Fc", api.take().target());
    }

    @Test
    void getRejectsAnArrayBody() {
        api.on("/api/v2/optimizations/", FakeServer.json(200, "[]"));
        assertThrows(CoolhandException.class, () -> service().getOptimization("opt1"));
    }

    @Test
    void errorStatusesSurfaceAsCoolhandHttpException() {
        OptimizationService s = service();
        for (int status : new int[] {401, 404, 422, 504}) {
            api.on("/api/v2/optimizations", FakeServer.json(status, "{\"errors\":{\"x\":[\"y\"]}}"));
            assertEquals(status, assertThrows(CoolhandHttpException.class, () -> s.listOptimizations(null)).status());
            assertEquals(status, assertThrows(CoolhandHttpException.class, () -> s.getOptimization("opt1")).status());
        }
    }

    @Test
    void listRejectsABodyThatIsNotAnArray() {
        api.on("/api/v2/optimizations", FakeServer.json(200, "{}"));
        assertThrows(CoolhandException.class, () -> service().listOptimizations(null));
    }

    @Test
    void theClientExposesBothCalls() {
        api.on("/api/v2/optimizations", FakeServer.json(200, "[" + PROPOSED + "]"));
        try (Coolhand coolhand = new Coolhand(CoolhandOptions.builder().apiKey(TestSupport.API_KEY).baseUrl(api.baseUrl())
                .silent(true).build())) {
            assertEquals("opt1", coolhand.listOptimizations(ListOptimizationsParams.NONE).items().get(0).id());
            api.take();
            api.on("/api/v2/optimizations/", FakeServer.json(200, PROPOSED));
            assertEquals("opt1", coolhand.getOptimization("opt1").optimization().id());
        }
    }
}
