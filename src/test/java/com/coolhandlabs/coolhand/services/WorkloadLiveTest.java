package com.coolhandlabs.coolhand.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.coolhandlabs.coolhand.CoolhandHttpException;
import com.coolhandlabs.coolhand.model.Page;
import com.coolhandlabs.coolhand.model.SearchWorkloadsParams;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * Opt-in: runs only when {@code COOLHAND_LIVE_BASE_URL} and {@code COOLHAND_LIVE_API_KEY} (a private
 * key) are both set, and only reads.
 */
class WorkloadLiveTest {
    private static WorkloadService live() {
        String baseUrl = System.getenv("COOLHAND_LIVE_BASE_URL");
        String apiKey = System.getenv("COOLHAND_LIVE_API_KEY");
        assumeTrue(baseUrl != null && !baseUrl.isBlank() && apiKey != null && !apiKey.isBlank(),
                "set COOLHAND_LIVE_BASE_URL and COOLHAND_LIVE_API_KEY to run against a real server");
        return new WorkloadService(ServiceConfig.builder().apiKey(apiKey).baseUrl(baseUrl).build());
    }

    @Test
    void getWorkloadByHashidAndBySlugMatchesTheListRow() {
        WorkloadService s = live();
        Page<JsonNode> page = s.searchWorkloads(SearchWorkloadsParams.builder().per(5).build());
        assumeTrue(!page.items().isEmpty(), "the account has no workloads to fetch");
        JsonNode row = page.items().get(0);
        String id = row.get("id").asText();

        JsonNode byId = s.getWorkload(id);
        assertEquals(id, byId.get("id").asText());
        assertEquals(row.path("name").asText(), byId.path("name").asText());
        assertEquals(row.path("slug"), byId.path("slug"));
        assertEquals(row.path("url"), byId.path("url"));

        JsonNode slug = byId.path("slug");
        if (slug.isTextual()) {
            assertEquals(id, s.getWorkload(slug.asText()).get("id").asText());
            assertEquals(id, s.getWorkload(slug.asText().toUpperCase(Locale.ROOT)).get("id").asText());
        }
    }

    @Test
    void getWorkloadForAnUnknownIdIs404() {
        WorkloadService s = live();
        assertEquals(404, assertThrows(CoolhandHttpException.class, () -> s.getWorkload("no-such-workload-zz9")).status());
    }
}
