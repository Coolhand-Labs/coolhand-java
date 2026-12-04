package com.coolhandlabs.coolhand.model;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * Parameters for {@code registerExperiment}. Only the fields given are sent. Timestamps are an
 * {@link Instant} (sent as ISO 8601 UTC) or an ISO 8601 string passed through as is.
 *
 * @param key up to 255 characters of letters, digits and {@code _.:#/?!-}, not starting with
 *     {@code auto-} (required)
 * @param name display name (required)
 * @param evaluateAt when the test concludes (required)
 * @param arms 2-10 arms, exactly one champion (required); a null element is an
 *     {@link IllegalArgumentException}
 * @param hypothesis at most 2000 characters
 * @param kind {@code model}, {@code temperature}, {@code provider}, {@code mixed}, {@code prompt} or
 *     {@code custom} (server default {@code custom})
 * @param primaryMetric {@code correctness_pass_rate} (server default), {@code feedback}, {@code failures},
 *     {@code correctness_score}, {@code cost} or {@code latency}
 * @param startedAt when traffic starts counting (server default: now)
 * @param workloadId workload hashid
 */
public record RegisterExperimentParams(String key, String name, Object evaluateAt, List<RegisterExperimentArm> arms,
        String hypothesis, String kind, String primaryMetric, Object startedAt, String workloadId) {

    public RegisterExperimentParams {
        MetricsWindow.checkBound(evaluateAt, "evaluateAt");
        MetricsWindow.checkBound(startedAt, "startedAt");
        arms = arms == null ? null : Lists.copyWithoutNulls(arms, "registerExperiment: arms");
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Builder for {@link RegisterExperimentParams}. */
    public static final class Builder {
        private String key;
        private String name;
        private Object evaluateAt;
        private List<RegisterExperimentArm> arms;
        private String hypothesis;
        private String kind;
        private String primaryMetric;
        private Object startedAt;
        private String workloadId;

        private Builder() {}

        public Builder key(String v) { this.key = v; return this; }
        public Builder name(String v) { this.name = v; return this; }
        public Builder evaluateAt(Instant v) { this.evaluateAt = v; return this; }
        public Builder evaluateAt(String v) { this.evaluateAt = v; return this; }
        public Builder arms(List<RegisterExperimentArm> v) { this.arms = v; return this; }
        public Builder arms(RegisterExperimentArm... v) { this.arms = v == null ? null : Arrays.asList(v.clone()); return this; }
        public Builder hypothesis(String v) { this.hypothesis = v; return this; }
        public Builder kind(String v) { this.kind = v; return this; }
        public Builder primaryMetric(String v) { this.primaryMetric = v; return this; }
        public Builder startedAt(Instant v) { this.startedAt = v; return this; }
        public Builder startedAt(String v) { this.startedAt = v; return this; }
        public Builder workloadId(String v) { this.workloadId = v; return this; }

        public RegisterExperimentParams build() {
            return new RegisterExperimentParams(key, name, evaluateAt, arms, hypothesis, kind, primaryMetric, startedAt,
                    workloadId);
        }
    }
}
