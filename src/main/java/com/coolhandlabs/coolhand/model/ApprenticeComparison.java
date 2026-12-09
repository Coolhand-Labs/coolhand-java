package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.CoolhandException;
import com.coolhandlabs.coolhand.Pagination;
import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * How a Squishling apprentice (an LLM shadowing a Ruby implementation, the champion, which still
 * answers every call) compares with the champion, judged by what people did with the champion's
 * answers. See {@code docs/apprentice-comparison.md}.
 *
 * @param summary the comparison over every call in the window (the newest ones when {@code truncated})
 * @param examples one page of calls; {@code summary} is not paginated
 * @param pagination read from the {@code X-Page}/{@code X-Per-Page}/{@code X-Total-Count}/
 *     {@code X-Total-Pages} headers, which count {@code examples}
 */
public record ApprenticeComparison(Summary summary, List<Example> examples, Pagination pagination) {
    public ApprenticeComparison {
        examples = List.copyOf(examples);
    }

    /** How one apprentice call turned out. */
    public enum Category {
        BOTH_RIGHT, APPRENTICE_RIGHT, CHAMPION_RIGHT, BOTH_WRONG, WEAK_NEGATIVE, UNRESOLVED_DISAGREEMENT,
        AGREEMENT_UNLABELLED;

        /** The value sent and received on the wire, e.g. {@code "apprentice_right"}. */
        public String wireName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** The server's sign test: {@code INSUFFICIENT_DATA} until {@code decisive} reaches {@code minDecisive}. */
    public enum Verdict { INSUFFICIENT_DATA, NO_DIFFERENCE, APPRENTICE_BETTER, CHAMPION_BETTER }

    /** What showed who was right on a call. */
    public enum Evidence { STRUCTURED, LEGACY }

    /**
     * The window the summary covers.
     *
     * @param from ISO-8601 start
     * @param to ISO-8601 end
     */
    public record Window(String from, String to) {}

    /**
     * The paired exact sign test over calls where the two answers differed and a person's action
     * showed which was right.
     *
     * @param apprenticeRight calls where the apprentice was right
     * @param championRight calls where the champion was right
     * @param legacyApprenticeRight wording-based evidence that the apprentice was right; reported but not
     *     part of the test
     * @param decisive {@code apprenticeRight + championRight}
     * @param minDecisive decisive calls needed before the verdict is anything but insufficient data
     * @param pValue the test's p-value
     * @param verdict the server's verdict
     */
    public record Comparison(long apprenticeRight, long championRight, long legacyApprenticeRight, long decisive,
            long minDecisive, double pValue, Verdict verdict) {}

    /**
     * The summary over the window.
     *
     * @param answerKey the answer field compared, or {@code null} when no call carried one
     * @param window the window covered
     * @param calls apprentice calls in the window
     * @param callsWithoutAnswerKey calls whose answer lacks the answer key, so can't be compared
     * @param agreementRate share of calls where the two agreed, or {@code null}
     * @param disagreements calls where the two differed
     * @param labelCoverage the share of disagreements a person's action settled, or {@code null}
     * @param truncated the server's call cap was hit, so the summary covers only the newest calls
     * @param counts calls per category wire name
     * @param comparison the sign test
     * @param byChampionAnswer open-ended breakdown (the API definition leaves its shape open)
     * @param byApprenticeConfidence open-ended breakdown (the API definition leaves its shape open)
     */
    public record Summary(String answerKey, Window window, long calls, long callsWithoutAnswerKey,
            Double agreementRate, long disagreements, Double labelCoverage, boolean truncated,
            Map<String, Long> counts, Comparison comparison, JsonNode byChampionAnswer,
            JsonNode byApprenticeConfidence) {
        public Summary {
            counts = Map.copyOf(counts);
        }
    }

    /**
     * One apprentice call.
     *
     * @param logId request log hashid
     * @param callId call id
     * @param createdAt ISO-8601 creation time
     * @param category how the call turned out
     * @param agree whether the two answers agreed
     * @param apprenticeAnswer the apprentice's answer, or {@code null}
     * @param championAnswer the champion's answer, or {@code null}
     * @param apprenticeConfidence the apprentice's confidence, or {@code null}
     * @param humanAnswer the answer a person chose, or {@code null}
     * @param evidence what showed who was right, or {@code null}
     * @param humanFeedbackId feedback hashid, or {@code null}
     */
    public record Example(String logId, String callId, String createdAt, Category category, boolean agree,
            String apprenticeAnswer, String championAnswer, Double apprenticeConfidence, String humanAnswer,
            Evidence evidence, String humanFeedbackId) {}

    /**
     * Reads a response body.
     *
     * @throws CoolhandException if the body is not shaped as the API definition says
     */
    public static ApprenticeComparison fromJson(JsonNode body, Pagination pagination) {
        JsonNode summary = object(body, "summary");
        JsonNode examples = body.get("examples");
        if (examples == null || !examples.isArray()) {
            throw malformed("examples");
        }
        List<Example> out = new ArrayList<>(examples.size());
        for (JsonNode example : examples) {
            out.add(example(example));
        }
        return new ApprenticeComparison(summary(summary), out, pagination);
    }

    private static Summary summary(JsonNode n) {
        JsonNode window = object(n, "window");
        JsonNode counts = object(n, "counts");
        Map<String, Long> countMap = new LinkedHashMap<>();
        counts.fields().forEachRemaining(e -> countMap.put(e.getKey(), integer(e.getValue(), "counts." + e.getKey())));
        return new Summary(Json.text(n, "answer_key"),
                new Window(Json.text(window, "from"), Json.text(window, "to")),
                integer(n.get("calls"), "calls"),
                integer(n.get("calls_without_answer_key"), "calls_without_answer_key"),
                nullableNumber(n, "agreement_rate"),
                integer(n.get("disagreements"), "disagreements"),
                nullableNumber(n, "label_coverage"),
                Json.bool(n, "truncated") == Boolean.TRUE,
                countMap, comparison(object(n, "comparison")),
                object(n, "by_champion_answer"), object(n, "by_apprentice_confidence"));
    }

    private static Comparison comparison(JsonNode n) {
        JsonNode pValue = n.get("p_value");
        if (pValue == null || !pValue.isNumber()) {
            throw malformed("comparison.p_value");
        }
        return new Comparison(integer(n.get("apprentice_right"), "comparison.apprentice_right"),
                integer(n.get("champion_right"), "comparison.champion_right"),
                integer(n.get("legacy_apprentice_right"), "comparison.legacy_apprentice_right"),
                integer(n.get("decisive"), "comparison.decisive"),
                integer(n.get("min_decisive"), "comparison.min_decisive"),
                pValue.doubleValue(), wire(Verdict.class, Json.text(n, "verdict"), "comparison.verdict"));
    }

    private static Example example(JsonNode n) {
        if (!n.isObject()) {
            throw malformed("examples[]");
        }
        String evidence = Json.text(n, "evidence");
        return new Example(Json.text(n, "log_id"), Json.text(n, "call_id"), Json.text(n, "created_at"),
                wire(Category.class, Json.text(n, "category"), "examples[].category"),
                Json.bool(n, "agree") == Boolean.TRUE,
                Json.text(n, "apprentice_answer"), Json.text(n, "champion_answer"),
                nullableNumber(n, "apprentice_confidence"), Json.text(n, "human_answer"),
                evidence == null ? null : wire(Evidence.class, evidence, "examples[].evidence"),
                Json.text(n, "human_feedback_id"));
    }

    private static JsonNode object(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isObject()) {
            throw malformed(field);
        }
        return value;
    }

    private static long integer(JsonNode value, String field) {
        if (value == null || !value.isIntegralNumber()) {
            throw malformed(field);
        }
        return value.longValue();
    }

    private static Double nullableNumber(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isNumber()) {
            throw malformed(field);
        }
        return value.doubleValue();
    }

    private static <E extends Enum<E>> E wire(Class<E> type, String value, String field) {
        for (E constant : type.getEnumConstants()) {
            if (constant.name().toLowerCase(Locale.ROOT).equals(value)) {
                return constant;
            }
        }
        throw malformed(field);
    }

    private static CoolhandException malformed(String field) {
        return new CoolhandException("Apprentice comparison response had a missing or invalid \"" + field + "\"");
    }
}
