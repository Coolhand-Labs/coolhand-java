package com.coolhandlabs.coolhand.model;

import java.time.Instant;

/**
 * Filters for {@code getApprenticeComparison}. Every field is optional; only the ones set are sent.
 * An unknown {@code category} or {@code workloadId}, or a bad window, is a {@code 422}. See
 * {@code docs/apprentice-comparison.md}.
 *
 * @param workloadId workload hashid
 * @param since window start ({@code Instant} or ISO-8601 {@code String}); default 30 days before {@code until}
 * @param until window end ({@code Instant} or ISO-8601 {@code String}); default now; must be after
 *     {@code since}, at most 180 days later
 * @param category only list {@code examples} with this outcome (the wire name, see
 *     {@link ApprenticeComparison.Category#wireName()}); the summary is unaffected
 * @param answerKey the answer field that is compared; default the first field ending in {@code _id}
 * @param page 1-based page of {@code examples}
 * @param per examples per page (server default 25, max 100), sent as {@code per}
 */
public record ApprenticeComparisonParams(String workloadId, Object since, Object until, String category,
        String answerKey, Integer page, Integer per) {

    public static final ApprenticeComparisonParams NONE = builder().build();

    public ApprenticeComparisonParams {
        MetricsWindow.checkBound(since, "since");
        MetricsWindow.checkBound(until, "until");
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Builder for {@link ApprenticeComparisonParams}. */
    public static final class Builder {
        private String workloadId;
        private Object since;
        private Object until;
        private String category;
        private String answerKey;
        private Integer page;
        private Integer per;

        private Builder() {}

        public Builder workloadId(String v) { this.workloadId = v; return this; }
        public Builder since(Instant v) { this.since = v; return this; }
        public Builder since(String v) { this.since = v; return this; }
        public Builder until(Instant v) { this.until = v; return this; }
        public Builder until(String v) { this.until = v; return this; }
        public Builder category(ApprenticeComparison.Category v) { this.category = v == null ? null : v.wireName(); return this; }
        public Builder category(String v) { this.category = v; return this; }
        public Builder answerKey(String v) { this.answerKey = v; return this; }
        public Builder page(int v) { this.page = v; return this; }
        public Builder per(int v) { this.per = v; return this; }

        public ApprenticeComparisonParams build() {
            return new ApprenticeComparisonParams(workloadId, since, until, category, answerKey, page, per);
        }
    }
}
