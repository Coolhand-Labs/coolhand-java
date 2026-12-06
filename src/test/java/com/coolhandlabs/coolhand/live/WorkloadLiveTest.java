package com.coolhandlabs.coolhand.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.coolhandlabs.coolhand.CoolhandHttpException;
import com.coolhandlabs.coolhand.model.Page;
import com.coolhandlabs.coolhand.model.SearchWorkloadsParams;
import com.coolhandlabs.coolhand.services.ServiceConfig;
import com.coolhandlabs.coolhand.services.WorkloadService;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * Proves {@code getWorkload} against a real Coolhand server. Skipped unless both
 * {@code COOLHAND_LIVE_BASE_URL} and {@code COOLHAND_LIVE_API_KEY} (a private key) are set.
 */
@EnabledIfEnvironmentVariable(named = "COOLHAND_LIVE_BASE_URL", matches = ".+")
@EnabledIfEnvironmentVariable(named = "COOLHAND_LIVE_API_KEY", matches = ".+")
class WorkloadLiveTest {
    private static final List<String> STABLE_FIELDS = List.of("id", "name", "description", "external_key", "reporter",
            "archived", "system", "merged", "maturity", "maturity_override", "archive_suggested", "template_count",
            "draft_template_count");

    private static WorkloadService service(String apiKey) {
        return new WorkloadService(ServiceConfig.builder()
                .apiKey(apiKey).baseUrl(System.getenv("COOLHAND_LIVE_BASE_URL")).build());
    }

    private static WorkloadService service() {
        return service(System.getenv("COOLHAND_LIVE_API_KEY"));
    }

    @Test
    void returnsTheWorkloadTheListReturnedWithoutListOnlyFields() {
        Page<JsonNode> page = service().searchWorkloads(SearchWorkloadsParams.builder().per(1).build());
        assertFalse(page.items().isEmpty());
        JsonNode listed = page.items().get(0);

        JsonNode fetched = service().getWorkload(listed.get("id").asText());

        assertFalse(fetched.has("metrics"));
        assertFalse(fetched.has("templates"));
        for (String field : STABLE_FIELDS) {
            assertTrue(fetched.has(field), "missing field " + field);
            // log_count and last_activity move with live traffic between the two calls, so they are not compared.
            assertEquals(listed.get(field), fetched.get(field), field);
        }
        assertTrue(fetched.has("log_count"));
        assertTrue(fetched.has("last_activity"));
    }

    @Test
    void unknownIdIs404() {
        assertEquals(404, assertThrows(CoolhandHttpException.class, () -> service().getWorkload("nosuchid00000")).status());
    }

    @Test
    void invalidKeyIs401() {
        assertEquals(401, assertThrows(CoolhandHttpException.class,
                () -> service("ch_priv_definitely_not_a_real_key").getWorkload("x")).status());
    }
}
