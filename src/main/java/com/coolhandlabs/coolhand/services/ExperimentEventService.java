package com.coolhandlabs.coolhand.services;

import com.coolhandlabs.coolhand.CoolhandHttpException;
import com.coolhandlabs.coolhand.internal.Background;
import com.coolhandlabs.coolhand.internal.Json;
import com.coolhandlabs.coolhand.internal.Log;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The experiment service: Squishling's registrations, exposures and endings, batched into
 * {@code POST /api/v2/experiment_events} with the key the SDK is configured with (the ingest key is
 * enough). Reach it as {@code coolhand.experiments()}.
 *
 * <p>{@link #register}, {@link #expose} and {@link #ended} serialize the event on the caller's thread,
 * queue it and return; they never throw. A background thread sends the queue one request at a time,
 * so events queued while a request is in flight go out together in the next one: at most 500 per
 * request, at most 50 of them registrations and endings (the rest wait, in order), under the 10MB body
 * limit. A network error, {@code 429} or {@code 5xx} is retried once after a second (the server
 * dedupes, so a resent batch is safe). A batch that still fails is logged as an error; a full queue
 * and every rejected event are logged as warnings. The sending thread is a daemon, so call
 * {@code Coolhand#flush(Duration)} (or {@link #flush(Duration)}) before the JVM exits.
 */
public final class ExperimentEventService extends BaseService {
    /** The endpoint's per-request limit. */
    public static final int MAX_EVENTS_PER_BATCH = 500;
    /** The endpoint rejects registrations and endings past this many in one request. */
    public static final int MAX_REGISTRATIONS_AND_ENDINGS_PER_BATCH = 50;
    /** Events held while the server is slow or unreachable; past this, new ones are dropped. */
    public static final int MAX_QUEUED_EVENTS = 10_000;
    // The server refuses an ingest-key body over 10MB with a 413; stay a little under it.
    static final int MAX_BATCH_BYTES = 10 * 1024 * 1024 - 1024;
    private static final String ENVELOPE_START = "{\"events\":[";
    private static final String ENVELOPE_END = "]}";
    private static final int ENVELOPE_BYTES = ENVELOPE_START.length() + ENVELOPE_END.length();
    private static final Duration DEFAULT_RETRY_DELAY = Duration.ofSeconds(1);
    private static final String REGISTERED = "experiment.registered";
    private static final String EXPOSURE = "experiment.exposure";
    private static final String ENDED = "experiment.ended";

    /** One serialized event; {@code label} names it in a warning, since the server reports only its index. */
    private record Queued(String json, int bytes, boolean capped, String label) {}

    private final Object lock = new Object();
    private final ArrayDeque<Queued> queue = new ArrayDeque<>();
    private final Duration retryDelay;
    private boolean sending;
    private boolean warnedFull;

    public ExperimentEventService(ServiceConfig config) {
        this(config, DEFAULT_RETRY_DELAY);
    }

    ExperimentEventService(ServiceConfig config, Duration retryDelay) {
        super(config, "/api/v2/experiment_events");
        this.retryDelay = retryDelay;
    }

    /** Queues an {@code experiment.registered} event, sent unchanged. Never throws. */
    public void register(Map<String, ?> event) {
        enqueue(REGISTERED, event);
    }

    /** Queues an {@code experiment.exposure} event, sent unchanged. Never throws. */
    public void expose(Map<String, ?> event) {
        enqueue(EXPOSURE, event);
    }

    /** Queues an {@code experiment.ended} event, sent unchanged. Never throws. */
    public void ended(Map<String, ?> event) {
        enqueue(ENDED, event);
    }

    /**
     * Waits until every queued event, including any queued meanwhile, has been sent (or dropped), up
     * to {@code timeout}.
     *
     * @return true if nothing was left pending
     */
    public boolean flush(Duration timeout) {
        return Background.awaitCondition(this::isIdle, timeout);
    }

    /** True when nothing is queued or being sent. */
    public boolean isIdle() {
        synchronized (lock) {
            return queue.isEmpty() && !sending;
        }
    }

    private void enqueue(String type, Map<String, ?> event) {
        try {
            Object actual = event == null ? null : event.get("type");
            if (!type.equals(actual)) {
                warn("dropped an experiment event: expected type \"" + type + "\", got "
                        + (actual == null ? "none" : Json.stringify(actual)));
                return;
            }
            // Serialized now, so a later change by the caller isn't sent and an unserializable event
            // can't sink the batch it would have joined.
            String json = Json.stringify(event);
            int bytes = json.getBytes(StandardCharsets.UTF_8).length;
            if (bytes + ENVELOPE_BYTES > MAX_BATCH_BYTES) {
                warn("dropped a " + type + " event: it is larger than the 10MB request limit");
                return;
            }
            Object id = EXPOSURE.equals(type) ? "call_id " + event.get("call_id") : "fingerprint " + event.get("fingerprint");
            Queued queued = new Queued(json, bytes, !EXPOSURE.equals(type),
                    type + " for \"" + event.get("experiment_key") + "\" (" + id + ")");
            boolean start;
            synchronized (lock) {
                if (queue.size() >= MAX_QUEUED_EVENTS) {
                    if (!warnedFull) {
                        warnedFull = true;
                        warn("experiment event queue is full (" + MAX_QUEUED_EVENTS + "); dropping new events until it drains");
                    }
                    return;
                }
                queue.addLast(queued);
                start = !sending;
                sending = true;
            }
            if (start) {
                startSending();
            }
        } catch (RuntimeException e) {
            warn("dropped a " + type + " event: " + describeError(e));
        }
    }

    private void startSending() {
        try {
            Background.executor().execute(this::sendAll);
        } catch (RuntimeException e) {
            synchronized (lock) {
                sending = false;
            }
            throw e;
        }
    }

    private void sendAll() {
        boolean drained = false;
        try {
            List<Queued> batch;
            while ((batch = takeBatch()) != null) {
                send(batch);
            }
            drained = true;
        } finally {
            if (!drained) {
                synchronized (lock) {
                    sending = false; // the next enqueue starts a new sender
                }
            }
        }
    }

    // In queue order, holding (for the next request) registrations and endings past the cap. Null,
    // and sending cleared under the same lock, once the queue is empty.
    private List<Queued> takeBatch() {
        synchronized (lock) {
            if (queue.isEmpty()) {
                sending = false;
                warnedFull = false;
                return null;
            }
            List<Queued> batch = new ArrayList<>();
            List<Queued> held = new ArrayList<>();
            long bytes = ENVELOPE_BYTES;
            int capped = 0;
            while (!queue.isEmpty() && batch.size() < MAX_EVENTS_PER_BATCH) {
                Queued event = queue.peekFirst();
                if (event.capped() && capped >= MAX_REGISTRATIONS_AND_ENDINGS_PER_BATCH) {
                    held.add(queue.pollFirst());
                    continue;
                }
                int next = event.bytes() + (batch.isEmpty() ? 0 : 1);
                if (!batch.isEmpty() && bytes + next > MAX_BATCH_BYTES) {
                    break;
                }
                bytes += next;
                if (event.capped()) {
                    capped++;
                }
                batch.add(queue.pollFirst());
            }
            for (int i = held.size() - 1; i >= 0; i--) {
                queue.addFirst(held.get(i));
            }
            if (queue.isEmpty()) {
                warnedFull = false;
            }
            return batch;
        }
    }

    private void send(List<Queued> batch) {
        if (dryRun) {
            log.info("🚫 DRY RUN: Skipping " + batch.size() + " experiment event(s)");
            return;
        }
        StringBuilder body = new StringBuilder(ENVELOPE_START);
        for (int i = 0; i < batch.size(); i++) {
            if (i > 0) {
                body.append(',');
            }
            body.append(batch.get(i).json());
        }
        String payload = body.append(ENVELOPE_END).toString();
        String text;
        try {
            text = post(payload);
        } catch (RuntimeException first) {
            if (!isRetryable(first)) {
                dropped(batch, first);
                return;
            }
            try {
                Thread.sleep(retryDelay.toMillis());
                text = post(payload);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                dropped(batch, e);
                return;
            } catch (RuntimeException second) {
                dropped(batch, second);
                return;
            }
        }
        try {
            reportRejected(text, batch);
        } catch (RuntimeException e) {
            warn("sent " + batch.size() + " experiment event(s) but could not read the results: " + describeError(e));
        }
    }

    private String post(String body) {
        return await(sendJsonText(apiEndpoint, "POST", body, "Experiment events")).text();
    }

    private static boolean isRetryable(RuntimeException error) {
        return !(error instanceof CoolhandHttpException http) || http.status() == 429 || http.status() >= 500;
    }

    // Like a failed log submission, reported whatever `silent` says.
    private void dropped(List<Queued> batch, Exception error) {
        Log.error("❌ Dropped " + batch.size() + " experiment event(s): " + describeError(error));
    }

    private void reportRejected(String text, List<Queued> batch) {
        JsonNode results = parseJsonObject(text, "Experiment events").path("results");
        for (JsonNode result : results) {
            if ("rejected".equals(Json.text(result, "status"))) {
                int index = result.path("index").asInt(-1);
                String label = index >= 0 && index < batch.size() ? batch.get(index).label()
                        : "experiment event " + Json.text(result, "index");
                warn(mask(label) + " was rejected: " + mask(String.valueOf(result.get("errors"))));
            }
        }
    }
}
