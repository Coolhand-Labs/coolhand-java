package com.coolhandlabs.coolhand.internal;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.OptionalLong;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

/**
 * Response body handler for Coolhand API calls that holds at most a fixed number of bytes in memory.
 *
 * <p>The API's JSON replies are far smaller and the largest file it serves (a client file) is 20 MB,
 * so the cap only stops a misbehaving or compromised {@code baseUrl} (or a proxy in front of it) from
 * making one read buffer without limit. The request timeout does not help there: it bounds the wait
 * for the response, not a body that keeps streaming.
 *
 * <ul>
 *   <li>A 2xx body past {@code maxBytes} cancels the download and fails with {@link
 *       ResponseTooLargeException}; a {@code Content-Length} over the cap is refused before any of the
 *       body is read.
 *   <li>Any other body is an error body, of which only a short excerpt is shown: reading stops at
 *       {@code errorReadLimit} bytes (cancelling the rest of the download) and what was read is returned.
 * </ul>
 */
public final class BoundedBody {
    /** The most a 2xx Coolhand response may hold, as coolhand-node's {@code MAX_RESPONSE_BYTES}. */
    public static final int MAX_RESPONSE_BYTES = CappedBuffer.MAX_BYTES;

    /** How much of an error body is read; error messages use only the first 2000 characters of it. */
    public static final int ERROR_BODY_READ_LIMIT = 64 * 1024;

    private BoundedBody() {}

    /** A 2xx response body was larger than the cap. */
    public static final class ResponseTooLargeException extends IOException {
        private static final long serialVersionUID = 1L;

        public ResponseTooLargeException(long maxBytes) {
            super("response body is larger than " + maxBytes + " bytes");
        }
    }

    /** The handler for Coolhand API responses, with the standard limits. */
    public static HttpResponse.BodyHandler<byte[]> handler() {
        return handler(MAX_RESPONSE_BYTES, ERROR_BODY_READ_LIMIT);
    }

    /** As {@link #handler()}, with explicit limits (for tests). */
    public static HttpResponse.BodyHandler<byte[]> handler(int maxBytes, int errorReadLimit) {
        return info -> {
            boolean success = info.statusCode() >= 200 && info.statusCode() < 300;
            if (success && declaredLength(info) > maxBytes) {
                return new Subscriber(REFUSE, true, maxBytes);
            }
            return success ? new Subscriber(maxBytes, true, maxBytes) : new Subscriber(errorReadLimit, false, maxBytes);
        };
    }

    private static long declaredLength(HttpResponse.ResponseInfo info) {
        try {
            OptionalLong length = info.headers().firstValueAsLong("content-length");
            return length.orElse(-1);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** A {@code limit} that fails the body before reading any of it (a declared length over the cap). */
    private static final long REFUSE = -1;

    private static final class Subscriber implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private final long limit;
        private final boolean failOnOverflow;
        private final int reportedMax;
        private Flow.Subscription subscription;
        private boolean done;

        Subscriber(long limit, boolean failOnOverflow, int reportedMax) {
            this.limit = limit;
            this.failOnOverflow = failOnOverflow;
            this.reportedMax = reportedMax;
        }

        @Override
        public CompletionStage<byte[]> getBody() {
            return result;
        }

        @Override
        public void onSubscribe(Flow.Subscription s) {
            subscription = s;
            if (limit == REFUSE) {
                fail(new ResponseTooLargeException(reportedMax));
                return;
            }
            s.request(Long.MAX_VALUE);
        }

        @Override
        public void onNext(List<ByteBuffer> items) {
            if (done) {
                return;
            }
            for (ByteBuffer item : items) {
                long room = limit - out.size();
                int n = item.remaining();
                if (n > room && failOnOverflow) {
                    fail(new ResponseTooLargeException(reportedMax));
                    return;
                }
                int take = (int) Math.min(n, room);
                byte[] bytes = new byte[take];
                item.get(bytes);
                out.write(bytes, 0, take);
                if (out.size() >= limit && !failOnOverflow) {
                    // An error body: the excerpt is all that is needed, so stop the download.
                    done = true;
                    subscription.cancel();
                    result.complete(out.toByteArray());
                    return;
                }
            }
        }

        @Override
        public void onError(Throwable throwable) {
            if (!done) {
                done = true;
                result.completeExceptionally(throwable);
            }
        }

        @Override
        public void onComplete() {
            if (!done) {
                done = true;
                result.complete(out.toByteArray());
            }
        }

        private void fail(Throwable error) {
            done = true;
            subscription.cancel();
            result.completeExceptionally(error);
        }
    }
}
