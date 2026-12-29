package com.coolhandlabs.coolhand.internal;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Accumulates bytes up to a cap, dropping (or partially truncating) anything beyond it instead of
 * growing without bound. Thread-safe: a capture can be finalized by a timer while the host reads.
 */
public final class CappedBuffer {
    /** Upper bound on captured or decompressed bodies, as coolhand-node's {@code MAX_DECOMPRESSED_BYTES}. */
    public static final int MAX_BYTES = 50 * 1024 * 1024;

    private final int maxBytes;
    private final Runnable onTruncate;
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private boolean truncated;

    public CappedBuffer(int maxBytes, Runnable onTruncate) {
        this.maxBytes = maxBytes;
        this.onTruncate = onTruncate;
    }

    public CappedBuffer(int maxBytes) {
        this(maxBytes, null);
    }

    public synchronized void push(byte[] chunk, int offset, int length) {
        // An empty chunk carries no data, so it can't overflow the cap.
        if (length <= 0) {
            return;
        }
        int remaining = maxBytes - out.size();
        if (remaining <= 0) {
            markTruncated();
            return;
        }
        if (length > remaining) {
            out.write(chunk, offset, remaining);
            markTruncated();
        } else {
            out.write(chunk, offset, length);
        }
    }

    public void push(byte[] chunk) {
        push(chunk, 0, chunk.length);
    }

    /** True once a chunk overflowed the cap (there was more data than fit). */
    public synchronized boolean isTruncated() {
        return truncated;
    }

    public synchronized int size() {
        return out.size();
    }

    public synchronized byte[] toByteArray() {
        return out.toByteArray();
    }

    /** The captured bytes as text, without a trailing partial UTF-8 character if the cap cut one. */
    public synchronized String text() {
        return decodeCapturedText(out.toByteArray(), truncated);
    }

    /**
     * {@code bytes} as UTF-8 text. When {@code truncated} (a byte cap cut the data), an incomplete
     * final character is dropped rather than logged as a stray {@code U+FFFD}; invalid bytes elsewhere
     * still decode to {@code U+FFFD}, as {@code new String(bytes, UTF_8)} does, and a BOM is kept.
     * Only the decoded copy changes, never the bytes.
     */
    public static String decodeCapturedText(byte[] bytes, boolean truncated) {
        if (!truncated) {
            return new String(bytes, StandardCharsets.UTF_8);
        }
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE);
        ByteBuffer in = ByteBuffer.wrap(bytes);
        CharBuffer scratch = CharBuffer.allocate(8192);
        CoderResult result;
        do {
            scratch.clear();
            // endOfInput=false leaves an incomplete trailing sequence unconsumed in `in`: the part dropped.
            result = decoder.decode(in, scratch, false);
        } while (result.isOverflow());
        // Decode the consumed prefix in one go, so the text is built once rather than via a char buffer as big as the body.
        return new String(bytes, 0, bytes.length - in.remaining(), StandardCharsets.UTF_8);
    }

    private void markTruncated() {
        if (truncated) {
            return;
        }
        truncated = true;
        if (onTruncate != null) {
            try {
                onTruncate.run();
            } catch (RuntimeException ignored) {
                // a logging callback must never break capture
            }
        }
    }
}
