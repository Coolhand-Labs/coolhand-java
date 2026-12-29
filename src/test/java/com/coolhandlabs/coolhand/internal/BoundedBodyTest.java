package com.coolhandlabs.coolhand.internal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.coolhandlabs.coolhand.support.FakeServer;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class BoundedBodyTest {
    private final FakeServer server = new FakeServer();
    private final HttpClient client = HttpClient.newHttpClient();

    @AfterEach
    void close() {
        server.close();
    }

    private HttpResponse<byte[]> get(int maxBytes, int errorReadLimit) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(server.baseUrl() + "/x")).timeout(Duration.ofSeconds(10)).build();
        return client.sendAsync(request, BoundedBody.handler(maxBytes, errorReadLimit)).get();
    }

    private static FakeServer.Responder chunked(int status, byte[] body) {
        return (req, ex) -> {
            ex.sendResponseHeaders(status, 0);
            try (OutputStream os = ex.getResponseBody()) {
                for (int i = 0; i < body.length; i += 1000) {
                    os.write(body, i, Math.min(1000, body.length - i));
                    os.flush();
                }
            }
        };
    }

    private static byte[] bytes(int n) {
        byte[] out = new byte[n];
        Arrays.fill(out, (byte) 'a');
        return out;
    }

    @Test
    void returnsABodyUpToTheCapUnchanged() throws Exception {
        server.on("/x", chunked(200, bytes(5000)));
        assertArrayEquals(bytes(5000), get(5000, 100).body());
    }

    @Test
    void failsAChunkedBodyThatPassesTheCap() {
        server.on("/x", chunked(200, bytes(20_000)));
        ExecutionException e = assertThrows(ExecutionException.class, () -> get(5000, 100));
        BoundedBody.ResponseTooLargeException cause = assertInstanceOf(BoundedBody.ResponseTooLargeException.class, e.getCause());
        assertEquals("response body is larger than 5000 bytes", cause.getMessage());
    }

    @Test
    void refusesAnOverCapContentLengthBeforeReadingTheBody() {
        server.on("/x", (req, ex) -> {
            ex.sendResponseHeaders(200, 1_000_000);
            ex.getResponseBody().write(bytes(10));
            ex.getResponseBody().flush();
            // never sends the rest: a client that waited for it would time out instead of failing here
            try {
                Thread.sleep(8000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        long start = System.nanoTime();
        ExecutionException e = assertThrows(ExecutionException.class, () -> get(5000, 100));
        assertInstanceOf(BoundedBody.ResponseTooLargeException.class, e.getCause());
        assertTrue(Duration.ofNanos(System.nanoTime() - start).compareTo(Duration.ofSeconds(4)) < 0);
    }

    @Test
    void readsOnlyTheStartOfAnErrorBody() throws Exception {
        server.on("/x", chunked(500, bytes(50_000)));
        HttpResponse<byte[]> response = get(1_000_000, 4000);
        assertEquals(500, response.statusCode());
        assertEquals(4000, response.body().length);
    }

    @Test
    void doesNotFailAnErrorBodyLargerThanTheCap() throws Exception {
        server.on("/x", chunked(502, bytes(20_000)));
        assertEquals(100, get(5000, 100).body().length);
    }

    @Test
    void defaultLimitsMatchCoolhandNode() {
        assertEquals(50 * 1024 * 1024, BoundedBody.MAX_RESPONSE_BYTES);
        assertEquals(64 * 1024, BoundedBody.ERROR_BODY_READ_LIMIT);
    }
}
