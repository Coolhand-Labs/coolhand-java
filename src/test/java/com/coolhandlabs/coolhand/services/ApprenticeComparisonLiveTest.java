package com.coolhandlabs.coolhand.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.coolhandlabs.coolhand.CoolhandHttpException;
import com.coolhandlabs.coolhand.model.ApprenticeComparison;
import com.coolhandlabs.coolhand.model.ApprenticeComparisonParams;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * End-to-end proof of {@code getApprenticeComparison} against a real Coolhand server. Skipped unless
 * {@code COOLHAND_LIVE_BASE_URL} and {@code COOLHAND_LIVE_API_KEY} (a private key) are both set. It
 * asserts shape and invariants, never the database's figures, and every request is read-only.
 */
@EnabledIfEnvironmentVariable(named = "COOLHAND_LIVE_BASE_URL", matches = ".+")
@EnabledIfEnvironmentVariable(named = "COOLHAND_LIVE_API_KEY", matches = ".+")
class ApprenticeComparisonLiveTest {
    private static ApprenticeComparisonService service(String key) {
        return new ApprenticeComparisonService(
                ServiceConfig.builder().apiKey(key).baseUrl(System.getenv("COOLHAND_LIVE_BASE_URL")).build());
    }

    private static ApprenticeComparisonService service() {
        return service(System.getenv("COOLHAND_LIVE_API_KEY"));
    }

    private static void assertShape(ApprenticeComparison result) {
        ApprenticeComparison.Summary summary = result.summary();
        assertTrue(summary.calls() >= 0);
        assertTrue(summary.window().from() != null && summary.window().to() != null);
        Instant.parse(summary.window().from());
        Instant.parse(summary.window().to());
        ApprenticeComparison.Comparison comparison = summary.comparison();
        assertEquals(comparison.apprenticeRight() + comparison.championRight(), comparison.decisive());
        assertTrue(comparison.verdict() != null);
        assertTrue(summary.byChampionAnswer().isObject());
        assertTrue(summary.byApprenticeConfidence().isObject());
        for (ApprenticeComparison.Example example : result.examples()) {
            assertTrue(example.logId() != null && example.callId() != null && example.category() != null);
            Instant.parse(example.createdAt());
        }
        assertTrue(result.pagination().totalCount() >= result.examples().size());
    }

    @Test
    void returnsTheSummaryExamplesAndPagination() {
        assertShape(service().getApprenticeComparison(null));
    }

    @Test
    void readsAnEmptyWindowAsARealZero() {
        ApprenticeComparison result = service().getApprenticeComparison(ApprenticeComparisonParams.builder()
                .since(Instant.parse("2020-01-01T00:00:00Z")).until(Instant.parse("2020-01-02T00:00:00Z")).build());

        assertShape(result);
        assertEquals(0, result.summary().calls());
        assertEquals(ApprenticeComparison.Verdict.INSUFFICIENT_DATA, result.summary().comparison().verdict());
        assertTrue(result.examples().isEmpty());
        assertEquals(0, result.pagination().totalCount());
    }

    @Test
    void honoursPerAndFiltersExamplesWithoutChangingTheSummary() {
        Instant until = Instant.now();
        ApprenticeComparison all = service().getApprenticeComparison(
                ApprenticeComparisonParams.builder().until(until).per(1).build());
        ApprenticeComparison filtered = service().getApprenticeComparison(ApprenticeComparisonParams.builder()
                .until(until).category(ApprenticeComparison.Category.BOTH_RIGHT).per(1).build());

        assertTrue(all.examples().size() <= 1);
        assertEquals(1, all.pagination().perPage());
        assertEquals(all.summary().calls(), filtered.summary().calls());
        filtered.examples().forEach(e -> assertEquals(ApprenticeComparison.Category.BOTH_RIGHT, e.category()));
    }

    @Test
    void rejectsBadInputWith422() {
        assertEquals(422, assertThrows(CoolhandHttpException.class, () -> service()
                .getApprenticeComparison(ApprenticeComparisonParams.builder().category("bogus").build())).status());
        assertEquals(422, assertThrows(CoolhandHttpException.class, () -> service()
                .getApprenticeComparison(ApprenticeComparisonParams.builder().workloadId("nosuchworkload").build()))
                .status());
        assertEquals(422, assertThrows(CoolhandHttpException.class, () -> service()
                .getApprenticeComparison(ApprenticeComparisonParams.builder().since("2025-01-01T00:00:00Z")
                        .until("2026-01-01T00:00:00Z").build())).status());
    }

    // The SDK refuses to be built without a key, so the server's own answer is read directly.
    @Test
    void isRejectedWith401WhenNoKeyIsSent() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                URI.create(System.getenv("COOLHAND_LIVE_BASE_URL") + "/api/v2/apprentice_comparisons"))
                .header("Accept", "application/json").GET().build();

        assertEquals(401, HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
    }

    @Test
    void rejectsAnInvalidKeyWith401() {
        assertEquals(401, assertThrows(CoolhandHttpException.class,
                () -> service("ch_priv_definitely_not_a_real_key").getApprenticeComparison(null)).status());
    }
}
