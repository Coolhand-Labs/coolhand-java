package com.coolhandlabs.coolhand.model;

/**
 * Filters for {@code listExperiments}. An unknown {@code status}, {@code origin} or {@code kind} is a
 * {@code 422}. See {@code docs/experiments.md}.
 *
 * @param status {@code running}, {@code concluded} or {@code cancelled}
 * @param origin {@code detected}, {@code bakeoff}, {@code api}, {@code admin} or {@code squishling}
 * @param kind {@code model}, {@code temperature}, {@code provider}, {@code mixed}, {@code prompt},
 *     {@code bakeoff} or {@code custom}
 * @param workloadId workload hashid
 * @param q case-insensitive substring of the experiment key or name; blank is ignored
 * @param page 1-based page
 * @param per page size (at most 100, default 25)
 */
public record ListExperimentsParams(String status, String origin, String kind, String workloadId, String q,
        Integer page, Integer per) {
    public static final ListExperimentsParams NONE = builder().build();

    public static Builder builder() {
        return new Builder();
    }

    /** Builder for {@link ListExperimentsParams}. */
    public static final class Builder {
        private String status;
        private String origin;
        private String kind;
        private String workloadId;
        private String q;
        private Integer page;
        private Integer per;

        private Builder() {}

        public Builder status(String v) { this.status = v; return this; }
        public Builder origin(String v) { this.origin = v; return this; }
        public Builder kind(String v) { this.kind = v; return this; }
        public Builder workloadId(String v) { this.workloadId = v; return this; }
        public Builder q(String v) { this.q = v; return this; }
        public Builder page(int v) { this.page = v; return this; }
        public Builder per(int v) { this.per = v; return this; }

        public ListExperimentsParams build() {
            return new ListExperimentsParams(status, origin, kind, workloadId, q, page, per);
        }
    }
}
