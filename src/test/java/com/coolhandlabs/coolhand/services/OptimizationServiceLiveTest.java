package com.coolhandlabs.coolhand.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.coolhandlabs.coolhand.CoolhandHttpException;
import com.coolhandlabs.coolhand.model.ListOptimizationsParams;
import com.coolhandlabs.coolhand.model.Optimization;
import com.coolhandlabs.coolhand.model.OptimizationDetail;
import com.coolhandlabs.coolhand.model.Page;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * Runs against a real Coolhand server and skips itself unless {@code COOLHAND_LIVE_BASE_URL} is set;
 * the tests that need a private key also need {@code COOLHAND_LIVE_API_KEY}. Read-only.
 */
@EnabledIfEnvironmentVariable(named = "COOLHAND_LIVE_BASE_URL", matches = ".+")
class OptimizationServiceLiveTest {
    private static final String BASE_URL = System.getenv("COOLHAND_LIVE_BASE_URL");
    private static final String API_KEY = System.getenv("COOLHAND_LIVE_API_KEY");

    private static OptimizationService service(String key) {
        return new OptimizationService(ServiceConfig.builder().apiKey(key).baseUrl(BASE_URL).build());
    }

    private static int statusWithoutKey(String path) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(BASE_URL.replaceAll("/+$", "") + path))
                .header("Accept", "application/json").GET().build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void requestsWithoutAKeyAreRejectedOnBothEndpoints() throws Exception {
        assertEquals(401, statusWithoutKey("/api/v2/optimizations"));
        assertEquals(401, statusWithoutKey("/api/v2/optimizations/does-not-exist"));
    }

    @Test
    void anInvalidKeyIsRejectedOnBothEndpoints() {
        OptimizationService s = service("not-a-real-key");
        assertEquals(401, assertThrows(CoolhandHttpException.class, () -> s.listOptimizations(null)).status());
        assertEquals(401, assertThrows(CoolhandHttpException.class, () -> s.getOptimization("does-not-exist")).status());
    }

    @Test
    void listsAndGetsWithAPrivateKey() {
        assumeTrue(API_KEY != null && !API_KEY.isBlank(), "COOLHAND_LIVE_API_KEY not set");
        OptimizationService s = service(API_KEY);

        Page<Optimization> page = s.listOptimizations(ListOptimizationsParams.builder().per(5).build());
        assertNotNull(page.pagination());
        assertEquals(5, page.pagination().perPage());
        assertTrue(page.items().size() <= 5);

        for (Optimization o : page.items()) {
            assertNotNull(o.id());
            assertNotNull(o.status());
            assertNotNull(o.createdAt());
            assertEquals("completed".equals(o.status()), o.completedAt().isPresent());
            assertEquals("completed".equals(o.status()), o.completionSource().isPresent());
            assertEquals("dismissed".equals(o.status()), o.dismissedAt().isPresent());
        }
        if (!page.items().isEmpty()) {
            Optimization first = page.items().get(0);
            OptimizationDetail detail = s.getOptimization(first.id());
            assertEquals(first.id(), detail.optimization().id());
            assertEquals("proposed".equals(first.status()), detail.agentInstructions().isPresent());
        }

        assertEquals(422, assertThrows(CoolhandHttpException.class,
                () -> s.listOptimizations(ListOptimizationsParams.builder().sortBy("nonsense").build())).status());
        assertEquals(404, assertThrows(CoolhandHttpException.class, () -> s.getOptimization("does-not-exist")).status());
        assertFalse(s.listOptimizations(ListOptimizationsParams.builder().search("zzzz-no-such-optimization-zzzz").build())
                .items().iterator().hasNext());
    }
}
