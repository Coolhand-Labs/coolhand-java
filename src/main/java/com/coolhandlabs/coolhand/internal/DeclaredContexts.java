package com.coolhandlabs.coolhand.internal;

import com.coolhandlabs.coolhand.DeclaredContext;
import com.coolhandlabs.coolhand.DeclaredExperiment;
import com.coolhandlabs.coolhand.DeclaredTemplate;
import com.coolhandlabs.coolhand.DeclaredWorkload;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Thread-scoped declared context (coolhand-node's {@code declared-context.ts}, with a
 * {@link ThreadLocal} in place of {@code AsyncLocalStorage}): validation, nesting and the current value.
 */
public final class DeclaredContexts {
    private static final ThreadLocal<DeclaredContext> CURRENT = new ThreadLocal<>();
    // Mirror the server's Experiment::KEY_FORMAT and DeclaredExperimentTag.
    private static final Pattern EXPERIMENT_KEY = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_.:#/?!-]*$");
    private static final Pattern FINGERPRINT = Pattern.compile("^[0-9a-f]{1,64}$");
    private static final int MAX_EXPERIMENT_KEY_LENGTH = 255;
    private static final int MAX_ARM_LENGTH = 100;
    private static final AtomicBoolean WARNED_INVALID_EXPERIMENT = new AtomicBoolean();

    private DeclaredContexts() {}

    /** Lets the next invalid experiment tag warn again. For tests. */
    public static void resetInvalidExperimentWarning() {
        WARNED_INVALID_EXPERIMENT.set(false);
    }

    /** The raw (possibly empty) context installed on this thread, or {@code null}. */
    public static DeclaredContext installed() {
        return CURRENT.get();
    }

    /** The declaration active on this thread; empty when none, or when the active one declares nothing. */
    public static Optional<DeclaredContext> current() {
        DeclaredContext ctx = CURRENT.get();
        return ctx == null || ctx.isEmpty() ? Optional.empty() : Optional.of(ctx);
    }

    /** Installs {@code ctx} (already merged) and returns what it replaced, for {@link #restore}. */
    public static DeclaredContext install(DeclaredContext ctx) {
        DeclaredContext previous = CURRENT.get();
        CURRENT.set(ctx);
        return previous;
    }

    public static void restore(DeclaredContext previous) {
        if (previous == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previous);
        }
    }

    private static String nonBlank(String value) {
        return value != null && !JsText.isBlank(value) ? value : null;
    }

    private static void validateKey(String field, String key) {
        String problem = EntityKeys.keyProblem(key);
        if (problem != null) {
            throw new IllegalArgumentException("withContext: " + field + ".key " + problem);
        }
    }

    private static DeclaredWorkload normalizeWorkload(DeclaredWorkload w) {
        String id = nonBlank(w.id());
        if (w.key() != null) {
            validateKey("workload", w.key());
        }
        if (id == null && w.key() == null) {
            throw new IllegalArgumentException("withContext: workload needs a non-blank \"id\" or a \"key\"");
        }
        if (w.description() != null) {
            String problem = EntityKeys.descriptionProblem(w.description());
            if (problem != null) {
                throw new IllegalArgumentException("withContext: workload.description " + problem);
            }
        }
        return new DeclaredWorkload(id, w.key(), w.name(), w.description());
    }

    private static DeclaredTemplate normalizeTemplate(DeclaredTemplate t) {
        String id = nonBlank(t.id());
        if (t.key() != null) {
            validateKey("template", t.key());
        }
        if (id == null && t.key() == null) {
            throw new IllegalArgumentException("withContext: template needs a non-blank \"id\" or a \"key\"");
        }
        return new DeclaredTemplate(id, t.key(), t.name());
    }

    private static boolean experimentKeyLike(String value, int maxLength) {
        return value != null && value.length() <= maxLength && EXPERIMENT_KEY.matcher(value).matches();
    }

    /**
     * The tag to declare, or {@code null} when it is invalid. Unlike a bad workload it never throws:
     * it is dropped with one warning per process, so a bad tag can't break the caller's LLM call or
     * flood its logs when every call is wrapped.
     */
    private static DeclaredExperiment normalizeExperiment(DeclaredExperiment e) {
        String fingerprint = e.fingerprint();
        if (experimentKeyLike(e.key(), MAX_EXPERIMENT_KEY_LENGTH) && experimentKeyLike(e.arm(), MAX_ARM_LENGTH)
                && (fingerprint == null || FINGERPRINT.matcher(fingerprint).matches())) {
            return e;
        }
        if (WARNED_INVALID_EXPERIMENT.compareAndSet(false, true)) {
            Log.warn("[coolhand-java] withContext: experiment ignored. It needs a key (at most 255 characters) and an "
                    + "arm (at most 100) made of letters, digits and _.:#/?!-, and an optional lowercase hex "
                    + "fingerprint. Later invalid experiment tags are dropped without a warning.");
        }
        return null;
    }

    /**
     * Validates {@code ctx} (throwing before anything runs) and merges it over {@code parent}: per
     * field the innermost value wins, workload/template/experiment are replaced wholesale, and a
     * context that sets a workload without a template does not inherit the outer template. An invalid
     * experiment clears the outer one rather than letting its calls count toward the outer arm.
     *
     * @throws IllegalArgumentException for a malformed declaration
     */
    public static DeclaredContext merge(DeclaredContext parent, DeclaredContext ctx) {
        if (ctx == null) {
            throw new IllegalArgumentException(
                    "withContext: first argument must be a DeclaredContext ({ reporter, workload, template, experiment })");
        }
        String reporter = nonBlank(ctx.reporter());
        DeclaredWorkload workload = ctx.workload() == null ? null : normalizeWorkload(ctx.workload());
        DeclaredTemplate template = ctx.template() == null ? null : normalizeTemplate(ctx.template());
        DeclaredExperiment experiment = ctx.experiment() == null
                ? parent == null ? null : parent.experiment()
                : normalizeExperiment(ctx.experiment());

        String mergedReporter = reporter != null ? reporter : parent == null ? null : parent.reporter();
        DeclaredWorkload mergedWorkload = workload != null ? workload : parent == null ? null : parent.workload();
        DeclaredTemplate mergedTemplate = template != null ? template
                : workload != null || parent == null ? null : parent.template();

        // A template key is find-or-created under a workload; with none, the server 422s and drops the log.
        if (mergedTemplate != null && mergedTemplate.key() != null && mergedTemplate.id() == null
                && mergedWorkload == null) {
            throw new IllegalArgumentException(
                    "withContext: template.key needs a workload in this or an enclosing withContext (or use template.id)");
        }
        return new DeclaredContext(mergedReporter, mergedWorkload, mergedTemplate, experiment);
    }
}
