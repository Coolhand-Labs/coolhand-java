package com.coolhandlabs.coolhand.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;

class InternalUtilsTest {
    @Test
    void cappedBufferTruncatesOnceAndIgnoresEmptyChunks() {
        AtomicInteger warnings = new AtomicInteger();
        CappedBuffer buffer = new CappedBuffer(5, warnings::incrementAndGet);
        buffer.push("abc".getBytes(StandardCharsets.UTF_8));
        buffer.push("defg".getBytes(StandardCharsets.UTF_8));
        buffer.push("h".getBytes(StandardCharsets.UTF_8));
        assertEquals("abcde", new String(buffer.toByteArray(), StandardCharsets.UTF_8));
        assertTrue(buffer.isTruncated());
        assertEquals(1, warnings.get());

        CappedBuffer exact = new CappedBuffer(3);
        exact.push("abc".getBytes(StandardCharsets.UTF_8));
        exact.push(new byte[0]);
        assertFalse(exact.isTruncated());
    }

    // "é" is C3 A9, "€" is E2 82 AC, "😀" is F0 9F 98 80.
    private static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void cappedTextDropsAnIncompleteTrailingCharacterOnlyAfterTruncation() {
        // The cap cuts the 4-byte emoji after 2 of its bytes.
        CappedBuffer buffer = new CappedBuffer(7);
        buffer.push(utf8("ab€😀"));
        assertTrue(buffer.isTruncated());
        assertEquals("ab€", buffer.text());

        // Without truncation the bytes decode as they always did.
        CappedBuffer whole = new CappedBuffer(100);
        whole.push(utf8("ab€😀"));
        assertEquals("ab€😀", whole.text());

        // Every cut point of a 2-, 3- and 4-byte character yields no replacement character.
        byte[] all = utf8("é€😀");
        for (int cut = 0; cut <= all.length; cut++) {
            String text = CappedBuffer.decodeCapturedText(Arrays.copyOf(all, cut), true);
            assertFalse(text.contains("\uFFFD"), "cut at " + cut);
            assertTrue("é€😀".startsWith(text), "cut at " + cut);
        }
    }

    @Test
    void cappedTextKeepsInvalidBytesAndTheBomAsBefore() {
        byte[] invalid = {'a', (byte) 0xFF, 'b', (byte) 0xC3};
        assertEquals("a\uFFFDb", CappedBuffer.decodeCapturedText(invalid, true));
        assertEquals("a\uFFFDb\uFFFD", CappedBuffer.decodeCapturedText(invalid, false));
        assertEquals("\uFEFFhi", CappedBuffer.decodeCapturedText(new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'h', 'i'}, true));
    }

    @Test
    void decompressDropsAnIncompleteCharacterFromATruncatedBody() throws IOException {
        byte[] cut = Arrays.copyOf(utf8("{\"a\":\"€\"}"), 7); // ends after the first byte of "€"
        assertEquals("{\"a\":\"", Decompress.decompress(cut, null, null, false, true));
        assertEquals("{\"a\":\"\uFFFD", Decompress.decompress(cut, null, null, false, false));
        assertEquals("{\"a\":\"", Decompress.decompress(cut, "identity", null, false, true));
        // A gzip stream that is cut too falls back to the raw text, which is trimmed the same way.
        assertEquals("not gzip ", Decompress.decompress(Arrays.copyOf(utf8("not gzip €"), 10), "gzip", null, false, true));
    }

    @Test
    void decompressDropsAnIncompleteCharacterFromAPartialInflatedPrefix() throws IOException {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 4000; i++) {
            text.append("€😀é");
        }
        byte[] full = gzip(text.toString());
        byte[] prefix = Arrays.copyOf(full, full.length / 2);
        String out = Decompress.decompress(prefix, "gzip", null, true, true);
        assertTrue(out.length() > 100);
        assertFalse(out.contains("\uFFFD"));
    }

    private static byte[] gzip(String s) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(s.getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    private static byte[] deflate(String s, boolean raw) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DeflaterOutputStream d = new DeflaterOutputStream(out, new Deflater(Deflater.DEFAULT_COMPRESSION, raw))) {
            d.write(s.getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    @Test
    void decompressesGzipAndBothDeflateFlavours() throws IOException {
        assertEquals("{\"a\":1}", Decompress.decompress(gzip("{\"a\":1}"), "gzip", null, false));
        assertEquals("{\"a\":1}", Decompress.decompress(gzip("{\"a\":1}"), " X-GZIP ", null, false));
        assertEquals("zlib", Decompress.decompress(deflate("zlib", false), "deflate", null, false));
        assertEquals("raw", Decompress.decompress(deflate("raw", true), "deflate", null, false));
        assertEquals("plain", Decompress.decompress("plain".getBytes(StandardCharsets.UTF_8), null, null, false));
        assertEquals("plain", Decompress.decompress("plain".getBytes(StandardCharsets.UTF_8), "identity", null, false));
    }

    @Test
    void fallsBackToTextWhenDecompressionFails() {
        AtomicInteger warned = new AtomicInteger();
        assertEquals("not gzip", Decompress.decompress("not gzip".getBytes(StandardCharsets.UTF_8), "gzip",
                m -> warned.incrementAndGet(), false));
        assertEquals(1, warned.get());
    }

    @Test
    void decodesAsMuchAsAPartialGzipPrefixAllows() throws IOException {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 2000; i++) {
            text.append("data: {\"i\":").append(i).append("}\n\n");
        }
        byte[] full = gzip(text.toString());
        byte[] prefix = Arrays.copyOf(full, full.length - 20);
        String out = Decompress.decompress(prefix, "gzip", null, true);
        assertTrue(out.startsWith("data: {\"i\":0}"));
        assertTrue(out.length() > 1000);
    }

    @Test
    void parseBodyMirrorsJsonParse() {
        assertNull(BodyParser.parseBody(null));
        assertNull(BodyParser.parseBody(""));
        assertEquals("{\"a\":1}", BodyParser.parseBody("{\"a\":1}").toString());
        assertEquals("{\"a\":1}\n2\n\"x\"", BodyParser.parseBody("[{\"a\":1},2,\"x\"]").textValue());
        assertEquals("{\"a\":1}\n{\"b\":2}", BodyParser.parseBody("{\"a\":1}\n{\"b\":2}").textValue());
        assertEquals("not json", BodyParser.parseBody("not json").textValue());
        assertEquals(42, BodyParser.parseBody("42").intValue());
    }

    @Test
    void jsTextMatchesJavaScript() {
        assertEquals("a%20b%2Fc~!*'()", JsText.encodeURIComponent("a b/c~!*'()"));
        assertEquals("q%5Bs%5D=a+b", JsText.formEncode("q[s]") + "=" + JsText.formEncode("a b"));
        assertEquals("x", JsText.trim(" ﻿ x  \n"));
        assertEquals("2026-01-02T03:04:05.000Z", JsText.isoTimestamp(Instant.parse("2026-01-02T03:04:05Z")));
        assertEquals("2", JsText.jsNumber(2.0));
        assertEquals("0.5", JsText.jsNumber(0.5));
        assertEquals("a b", JsText.decodeFormLenient("a+b"));
        assertEquals("%zz", JsText.decodeFormLenient("%zz"));
    }

    @Test
    void urlPartsReadLikeWhatwgUrl() {
        UrlParts u = UrlParts.parse("HTTPS://User:Pw@API.Example.com:443/a/./b/../c?x=1#f");
        assertEquals("https", u.scheme);
        assertEquals("api.example.com", u.hostname);
        assertNull(u.port);
        assertEquals("/a/c", u.path);
        assertEquals("x=1", u.query);
        assertEquals("https://User:Pw@api.example.com/a/c?x=1#f", u.href());
        assertEquals("https://api.example.com/a/c?y=2#f", u.href(true, "y=2"));
        assertEquals("/", UrlParts.parse("https://example.com").path);
        assertEquals("[::1]", UrlParts.parse("http://[::1]:3000/x").hostname);
        assertEquals(3000, UrlParts.parse("http://[::1]:3000/x").port);
        assertNull(UrlParts.parse("/relative"));
        assertNull(UrlParts.parse("https://host:99999/"));
    }

    @Test
    void entityKeysMirrorTheServerRules() {
        assertNull(EntityKeys.keyProblem("Parser#call/squish:L2"));
        assertEquals("must not be blank", EntityKeys.keyProblem(""));
        assertEquals("must not contain \"//\"", EntityKeys.keyProblem("a//b"));
        assertEquals("must be at most 1000 characters", EntityKeys.descriptionProblem("x".repeat(1001)));
    }
}
