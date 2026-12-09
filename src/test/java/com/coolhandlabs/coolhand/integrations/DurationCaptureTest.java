package com.coolhandlabs.coolhand.integrations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.coolhandlabs.coolhand.Coolhand;
import com.coolhandlabs.coolhand.integrations.httpclient.CoolhandHttpClient;
import com.coolhandlabs.coolhand.integrations.okhttp.CoolhandInterceptor;
import com.coolhandlabs.coolhand.support.FakeServer;
import com.coolhandlabs.coolhand.support.TestSupport;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@code raw_request.duration_ms} is measured in the shared interception layer, so every integration sends it. */
class DurationCaptureTest {
    private static final MediaType JSON = MediaType.get("application/json");
    private static final long DELAY_MS = 300;
    private final FakeServer provider = new FakeServer();
    private final FakeServer coolhandApi = new FakeServer();
    private OkHttpClient okHttp;
    private HttpClient javaHttp;

    @BeforeEach
    void setUp(@TempDir Path dir) {
        Coolhand coolhand = TestSupport.coolhand(coolhandApi, TestSupport.localPatterns(dir, "OpenAI", "authorization"));
        okHttp = new OkHttpClient.Builder().addInterceptor(new CoolhandInterceptor(coolhand)).build();
        javaHttp = CoolhandHttpClient.wrap(HttpClient.newHttpClient(), coolhand);
    }

    @AfterEach
    void tearDown() {
        provider.close();
        coolhandApi.close();
    }

    private Request chat() {
        return new Request.Builder().url(provider.baseUrl() + "/v1/chat/completions")
                .post(RequestBody.create("{}", JSON)).build();
    }

    private JsonNode loggedRaw() {
        return coolhandApi.take().json().at("/llm_request_log/raw_request");
    }

    private static long durationOf(JsonNode raw) {
        JsonNode duration = raw.get("duration_ms");
        assertNotNull(duration, "duration_ms missing from " + raw);
        assertTrue(duration.isIntegralNumber(), "duration_ms must be an integer: " + duration);
        return duration.longValue();
    }

    private static void assertPlausible(long durationMs, long atLeast) {
        assertTrue(durationMs >= atLeast, "duration_ms " + durationMs + " is shorter than the " + atLeast + " ms delay");
        assertTrue(durationMs < 10_000, "duration_ms " + durationMs + " is implausibly long");
    }

    @Test
    void aSlowSuccessfulCallReportsItsElapsedTime() throws IOException {
        provider.on("/v1/chat/completions", FakeServer.delayed(Duration.ofMillis(DELAY_MS), FakeServer.json(200, "{\"id\":\"x\"}")));
        try (Response response = okHttp.newCall(chat()).execute()) {
            response.body().string();
        }
        assertPlausible(durationOf(loggedRaw()), DELAY_MS - 20);
    }

    @Test
    void anHttpErrorResponseReportsItsRealElapsedTimeNotZero() throws IOException {
        provider.on("/v1/chat/completions",
                FakeServer.delayed(Duration.ofMillis(DELAY_MS), FakeServer.json(500, "{\"error\":{\"message\":\"boom\"}}")));
        try (Response response = okHttp.newCall(chat()).execute()) {
            assertEquals(500, response.code());
            response.body().string();
        }
        JsonNode raw = loggedRaw();
        assertEquals(500, raw.get("status_code").intValue());
        assertPlausible(durationOf(raw), DELAY_MS - 20);
    }

    @Test
    void aStreamedResponseIsTimedToTheEndOfTheStream() throws IOException {
        // six events, 100 ms after each: the stream ends no sooner than 500 ms after the request starts
        provider.on("/v1/chat/completions", FakeServer.sse(HttpClientIntegrationTest.SSE, Duration.ofMillis(100)));
        try (Response response = okHttp.newCall(chat()).execute()) {
            response.body().string();
        }
        assertPlausible(durationOf(loggedRaw()), 500 - 20);
    }

    @Test
    void anAbandonedStreamReportsTheTimeUntilItWasAbandoned() throws IOException {
        provider.on("/v1/chat/completions", FakeServer.sse(HttpClientIntegrationTest.SSE, Duration.ofMillis(500)));
        try (Response response = okHttp.newCall(chat()).execute()) {
            InputStream in = response.body().byteStream();
            assertTrue(in.read(new byte[32]) > 0);
        }
        JsonNode raw = loggedRaw();
        assertTrue(raw.get("stream_incomplete").booleanValue());
        long durationMs = durationOf(raw);
        assertTrue(durationMs < 2_000, "closed after the first event, but duration_ms was " + durationMs);
    }

    @Test
    void javaHttpClientCallsAreTimedToo() throws Exception {
        provider.on("/v1/chat/completions", FakeServer.delayed(Duration.ofMillis(DELAY_MS), FakeServer.json(200, "{\"id\":\"x\"}")));
        HttpRequest request = HttpRequest.newBuilder(URI.create(provider.baseUrl() + "/v1/chat/completions"))
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
        assertEquals(200, javaHttp.send(request, HttpResponse.BodyHandlers.ofString()).statusCode());
        JsonNode raw = loggedRaw();
        assertFalse(raw.get("duration_ms").isNull());
        assertPlausible(durationOf(raw), DELAY_MS - 20);
    }

    @Test
    void javaHttpClientStreamsAreTimedToTheEndOfTheStream() throws Exception {
        provider.on("/v1/chat/completions", FakeServer.sse(HttpClientIntegrationTest.SSE, Duration.ofMillis(100)));
        HttpRequest request = HttpRequest.newBuilder(URI.create(provider.baseUrl() + "/v1/chat/completions"))
                .POST(HttpRequest.BodyPublishers.ofString("{\"stream\":true}")).build();
        javaHttp.send(request, HttpResponse.BodyHandlers.ofLines()).body().count();
        assertPlausible(durationOf(loggedRaw()), 500 - 20);
    }
}
