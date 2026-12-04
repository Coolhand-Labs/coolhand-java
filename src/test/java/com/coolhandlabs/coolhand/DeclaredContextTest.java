package com.coolhandlabs.coolhand;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.coolhandlabs.coolhand.internal.DeclaredContexts;
import com.coolhandlabs.coolhand.internal.Json;
import com.coolhandlabs.coolhand.support.LogCapture;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class DeclaredContextTest {
    private static DeclaredContext ctx(String reporter, DeclaredWorkload w, DeclaredTemplate t) {
        return new DeclaredContext(reporter, w, t);
    }

    private static String json(Optional<DeclaredContext> c) {
        return c.map(Json::stringify).orElse("none");
    }

    @Test
    void noDeclarationOutsideABlock() {
        assertTrue(Coolhand.currentContext().isEmpty());
    }

    @Test
    void declaresReporterWorkloadAndTemplateAndReturnsTheResult() {
        String seen = Coolhand.withContext(
                ctx("squishling", DeclaredWorkload.ofKey("Parser#call").withName("Parser#call"),
                        DeclaredTemplate.ofKey("Parser#call/squish:L2")),
                () -> json(Coolhand.currentContext()));
        assertEquals("{\"reporter\":\"squishling\",\"workload\":{\"key\":\"Parser#call\",\"name\":\"Parser#call\"},"
                + "\"template\":{\"key\":\"Parser#call/squish:L2\"}}", seen);
        assertTrue(Coolhand.currentContext().isEmpty());
    }

    @Test
    void builderShorthandsProduceTheSameShape() {
        DeclaredContext built = DeclaredContext.builder().reporter("r").workload("w", "W", "desc").template("t", "T").build();
        assertEquals("{\"reporter\":\"r\",\"workload\":{\"key\":\"w\",\"name\":\"W\",\"description\":\"desc\"},"
                + "\"template\":{\"key\":\"t\",\"name\":\"T\"}}", Json.stringify(built));
    }

    @Test
    void innermostValueWinsPerField() {
        String seen = Coolhand.withContext(ctx("a", DeclaredWorkload.ofKey("w1"), null),
                () -> Coolhand.withContext(ctx("b", null, null), () -> json(Coolhand.currentContext())));
        assertEquals("{\"reporter\":\"b\",\"workload\":{\"key\":\"w1\"}}", seen);
    }

    @Test
    void workloadAndTemplateAreReplacedWholesale() {
        String seen = Coolhand.withContext(ctx(null, new DeclaredWorkload(null, "w1", "One", "d"), null),
                () -> Coolhand.withContext(ctx(null, DeclaredWorkload.ofId("abc"), null),
                        () -> json(Coolhand.currentContext())));
        assertEquals("{\"workload\":{\"id\":\"abc\"}}", seen);
    }

    @Test
    void aNewWorkloadDoesNotInheritTheOuterTemplate() {
        String seen = Coolhand.withContext(ctx(null, DeclaredWorkload.ofKey("w1"), DeclaredTemplate.ofKey("t1")),
                () -> Coolhand.withContext(ctx(null, DeclaredWorkload.ofKey("w2"), null),
                        () -> json(Coolhand.currentContext())));
        assertEquals("{\"workload\":{\"key\":\"w2\"}}", seen);
    }

    @Test
    void aTemplateAloneInheritsTheOuterWorkload() {
        String seen = Coolhand.withContext(ctx(null, DeclaredWorkload.ofKey("w1"), DeclaredTemplate.ofKey("t1")),
                () -> Coolhand.withContext(ctx(null, null, DeclaredTemplate.ofKey("t2")),
                        () -> json(Coolhand.currentContext())));
        assertEquals("{\"workload\":{\"key\":\"w1\"},\"template\":{\"key\":\"t2\"}}", seen);
    }

    @Test
    void restoresTheOuterContextAfterAnException() {
        Coolhand.withContext(ctx("outer", null, null), () -> {
            assertThrows(IllegalStateException.class, () -> Coolhand.withContext(ctx("inner", null, null), () -> {
                throw new IllegalStateException("boom");
            }));
            assertEquals("outer", Coolhand.currentContext().orElseThrow().reporter());
        });
        assertTrue(Coolhand.currentContext().isEmpty());
    }

    @Test
    void propagatesCheckedExceptionsUnchanged() {
        IOException thrown = new IOException("io");
        IOException caught = assertThrows(IOException.class, () -> Coolhand.withContext(ctx("r", null, null), () -> {
            if (thrown != null) {
                throw thrown;
            }
            return 1;
        }));
        assertSame(thrown, caught);
    }

    @Test
    void runnableOverloadRunsTheBlock() {
        AtomicReference<String> seen = new AtomicReference<>();
        Coolhand.withContext(ctx("r", null, null), () -> seen.set(Coolhand.currentContext().orElseThrow().reporter()));
        assertEquals("r", seen.get());
    }

    @Test
    void anEmptyDeclarationDeclaresNothing() {
        assertTrue(Coolhand.withContext(ctx(null, null, null), Coolhand::currentContext).isEmpty());
        assertTrue(Coolhand.withContext(ctx("   ", null, null), Coolhand::currentContext).isEmpty());
    }

    @Test
    void validatesBeforeTheBlockRuns() {
        AtomicReference<Boolean> ran = new AtomicReference<>(false);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> Coolhand.withContext(ctx(null, DeclaredWorkload.ofKey(" "), null), () -> ran.set(true)));
        assertEquals("withContext: workload.key must not be blank", e.getMessage());
        assertEquals(false, ran.get());
    }

    @Test
    void rejectsInvalidKeysAndDescriptions() {
        assertEquals("withContext: workload.key must not start or end with \"/\"", message(DeclaredWorkload.ofKey("/a"), null));
        assertEquals("withContext: workload.key must not contain \"//\"", message(DeclaredWorkload.ofKey("a//b"), null));
        assertEquals("withContext: workload.key must not have leading or trailing whitespace",
                message(DeclaredWorkload.ofKey(" a"), null));
        assertEquals("withContext: workload.key must not contain control or invisible characters",
                message(DeclaredWorkload.ofKey("a​b"), null));
        assertEquals("withContext: workload.key must be valid Unicode (contains a lone surrogate)",
                message(DeclaredWorkload.ofKey("a\uD800b"), null));
        assertEquals("withContext: workload.key must be at most 255 characters",
                message(DeclaredWorkload.ofKey("k".repeat(256)), null));
        assertEquals("withContext: workload.description must be at most 1000 characters",
                message(DeclaredWorkload.ofKey("k").withDescription("d".repeat(1001)), null));
        assertEquals("withContext: workload needs a non-blank \"id\" or a \"key\"",
                message(new DeclaredWorkload(" ", null, "n", null), null));
        assertEquals("withContext: template.key needs a workload in this or an enclosing withContext (or use template.id)",
                message(null, DeclaredTemplate.ofKey("t")));
        // 255 code points of an astral character are allowed (length is counted in code points)
        Coolhand.withContext(ctx(null, DeclaredWorkload.ofKey("😀".repeat(255)), null), () -> {});
    }

    @Test
    void aTemplateIdNeedsNoWorkload() {
        assertEquals("{\"template\":{\"id\":\"tid\"}}",
                Coolhand.withContext(ctx(null, null, DeclaredTemplate.ofId("tid")), () -> json(Coolhand.currentContext())));
    }

    private static String message(DeclaredWorkload w, DeclaredTemplate t) {
        return assertThrows(IllegalArgumentException.class, () -> Coolhand.withContext(ctx(null, w, t), () -> {})).getMessage();
    }

    @Test
    void wrapWithContextCarriesTheContextToAnotherThread() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Callable<Optional<DeclaredContext>> task = Coolhand.withContext(ctx("r", null, null),
                    () -> Coolhand.wrapWithContext(Coolhand::currentContext));
            assertEquals("r", pool.submit(task).get().orElseThrow().reporter());
            assertTrue(pool.submit(Coolhand::currentContext).get().isEmpty());
        } finally {
            pool.shutdownNow();
        }
    }

    // ------------------------------------------------------------------ experiment tags

    private static DeclaredContext exp(DeclaredExperiment e) {
        return DeclaredContext.builder().experiment(e).build();
    }

    private static final DeclaredExperiment CHALLENGER =
            DeclaredExperiment.of("TicketTriage#call/haiku_is_enough", "challenger").withFingerprint("3f9a1c2b4d5e");

    @Test
    void declaresAnExperimentArmWithNoWorkloadOrTemplate() {
        assertEquals("{\"experiment\":{\"key\":\"TicketTriage#call/haiku_is_enough\",\"arm\":\"challenger\","
                + "\"fingerprint\":\"3f9a1c2b4d5e\"}}", Coolhand.withContext(exp(CHALLENGER), () -> json(Coolhand.currentContext())));
    }

    @Test
    void declaresItBesideAWorkloadAndTemplateWithAnOptionalFingerprint() {
        DeclaredContext c = DeclaredContext.builder().workload(DeclaredWorkload.ofKey("w")).template(DeclaredTemplate.ofKey("t"))
                .experiment(DeclaredExperiment.of("k", "champion")).build();
        assertEquals("{\"workload\":{\"key\":\"w\"},\"template\":{\"key\":\"t\"},\"experiment\":{\"key\":\"k\",\"arm\":\"champion\"}}",
                Coolhand.withContext(c, () -> json(Coolhand.currentContext())));
    }

    @Test
    void acceptsThe255And100CharacterLimitsAndTheKeyAlphabet() {
        DeclaredExperiment longest = DeclaredExperiment.of("k".repeat(255), "a".repeat(100)).withFingerprint("f".repeat(64));
        assertEquals(longest, Coolhand.withContext(exp(longest), () -> Coolhand.currentContext().orElseThrow().experiment()));
        DeclaredExperiment symbols = DeclaredExperiment.of("0a_.:#/?!-", "B-1");
        assertEquals(symbols, Coolhand.withContext(exp(symbols), () -> Coolhand.currentContext().orElseThrow().experiment()));
    }

    @Test
    void dropsAnInvalidTagWithOneWarningPerProcessAndStillRunsTheBlock() {
        DeclaredContexts.resetInvalidExperimentWarning();
        List<DeclaredExperiment> invalid = List.of(
                DeclaredExperiment.of("k".repeat(256), "a"),
                DeclaredExperiment.of("k", "a".repeat(101)),
                DeclaredExperiment.of("-k", "a"),
                DeclaredExperiment.of("k é", "a"),
                DeclaredExperiment.of("k", null),
                DeclaredExperiment.of(null, "a"),
                DeclaredExperiment.of("k", "a").withFingerprint("ABC"),
                DeclaredExperiment.of("k", "a").withFingerprint(""),
                DeclaredExperiment.of("k", "a").withFingerprint("f".repeat(65)),
                DeclaredExperiment.of("k\n", "a"));
        try (LogCapture logs = new LogCapture()) {
            for (DeclaredExperiment e : invalid) {
                assertEquals("ran", Coolhand.withContext(exp(e), () -> {
                    assertTrue(Coolhand.currentContext().isEmpty(), e.toString());
                    return "ran";
                }));
            }
            assertEquals(1, logs.warningsContaining("withContext: experiment ignored").size());
        }
    }

    @Test
    void innerContextsInheritTheOuterTagEvenWithANewWorkload() {
        String seen = Coolhand.withContext(exp(CHALLENGER), () -> Coolhand.withContext(
                DeclaredContext.builder().workload(DeclaredWorkload.ofKey("w2")).build(), () -> json(Coolhand.currentContext())));
        assertEquals("{\"workload\":{\"key\":\"w2\"},\"experiment\":{\"key\":\"TicketTriage#call/haiku_is_enough\","
                + "\"arm\":\"challenger\",\"fingerprint\":\"3f9a1c2b4d5e\"}}", seen);
    }

    @Test
    void anInnerTagReplacesTheOuterOneAsAWhole() {
        DeclaredExperiment inner = DeclaredExperiment.of("other", "champion");
        assertEquals(inner, Coolhand.withContext(exp(CHALLENGER),
                () -> Coolhand.withContext(exp(inner), () -> Coolhand.currentContext().orElseThrow().experiment())));
    }

    @Test
    void anInvalidInnerTagClearsTheOuterOne() {
        Optional<DeclaredContext> seen = Coolhand.withContext(exp(CHALLENGER),
                () -> Coolhand.withContext(exp(DeclaredExperiment.of("k", "bad arm")), Coolhand::currentContext));
        assertTrue(seen.isEmpty());
    }
}
