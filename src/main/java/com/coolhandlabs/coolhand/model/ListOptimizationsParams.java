package com.coolhandlabs.coolhand.model;

/**
 * Filters for {@code listOptimizations}; every field is optional and unset ones are not sent. There is
 * no client id: the client comes from the API key. See {@code docs/optimizations.md}.
 *
 * @param status {@code draft}, {@code proposed}, {@code dismissed}, {@code completed} or {@code queued}
 * @param optimizationType {@code improvement}, {@code suggestion}, {@code setup}, {@code error_fix},
 *     {@code operational} or {@code wildcard_report}
 * @param category {@code cost_reduction}, {@code quality_improvement}, {@code maintenance},
 *     {@code feature_suggestion}, {@code best_practices}, {@code model_deprecation},
 *     {@code system_one_migration}, {@code task_decomposition} or {@code runtime_tool_install}
 * @param templateId only optimizations on this template (hashid)
 * @param workloadId only optimizations on templates in this workload (hashid)
 * @param optimizationId only this optimization (hashid)
 * @param search case-insensitive substring of the title, analysis or plan
 * @param daysBack created (or reopened) within this many days
 * @param sortBy {@code impact_desc} (server default), {@code complexity_asc} or {@code created_at_desc}
 * @param page 1-based page
 * @param per page size (server default 25, max 100)
 */
public record ListOptimizationsParams(String status, String optimizationType, String category, String templateId,
        String workloadId, String optimizationId, String search, Integer daysBack, String sortBy, Integer page,
        Integer per) {

    public static final ListOptimizationsParams NONE = builder().build();

    public static Builder builder() {
        return new Builder();
    }

    /** Builder for {@link ListOptimizationsParams}. */
    public static final class Builder {
        private String status;
        private String optimizationType;
        private String category;
        private String templateId;
        private String workloadId;
        private String optimizationId;
        private String search;
        private Integer daysBack;
        private String sortBy;
        private Integer page;
        private Integer per;

        private Builder() {}

        public Builder status(String v) { this.status = v; return this; }
        public Builder optimizationType(String v) { this.optimizationType = v; return this; }
        public Builder category(String v) { this.category = v; return this; }
        public Builder templateId(String v) { this.templateId = v; return this; }
        public Builder workloadId(String v) { this.workloadId = v; return this; }
        public Builder optimizationId(String v) { this.optimizationId = v; return this; }
        public Builder search(String v) { this.search = v; return this; }
        public Builder daysBack(int v) { this.daysBack = v; return this; }
        public Builder sortBy(String v) { this.sortBy = v; return this; }
        public Builder page(int v) { this.page = v; return this; }
        public Builder per(int v) { this.per = v; return this; }

        public ListOptimizationsParams build() {
            return new ListOptimizationsParams(status, optimizationType, category, templateId, workloadId, optimizationId,
                    search, daysBack, sortBy, page, per);
        }
    }
}
