package com.coolhandlabs.coolhand.model;

import java.time.Instant;

/**
 * Parameters for {@code updateExperiment}. Only the fields given are sent.
 *
 * @param name display name
 * @param hypothesis the hypothesis
 * @param primaryMetric while running: the metric that decides the winner (re-scores it)
 * @param evaluateAt while running: when it concludes ({@link Instant} or ISO 8601 string)
 * @param status {@code concluded} (scored one last time) or {@code cancelled}; an ended test can't be reopened
 */
public record UpdateExperimentParams(String name, String hypothesis, String primaryMetric, Object evaluateAt,
        String status) {

    public UpdateExperimentParams {
        MetricsWindow.checkBound(evaluateAt, "evaluateAt");
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Builder for {@link UpdateExperimentParams}. */
    public static final class Builder {
        private String name;
        private String hypothesis;
        private String primaryMetric;
        private Object evaluateAt;
        private String status;

        private Builder() {}

        public Builder name(String v) { this.name = v; return this; }
        public Builder hypothesis(String v) { this.hypothesis = v; return this; }
        public Builder primaryMetric(String v) { this.primaryMetric = v; return this; }
        public Builder evaluateAt(Instant v) { this.evaluateAt = v; return this; }
        public Builder evaluateAt(String v) { this.evaluateAt = v; return this; }
        public Builder status(String v) { this.status = v; return this; }

        public UpdateExperimentParams build() {
            return new UpdateExperimentParams(name, hypothesis, primaryMetric, evaluateAt, status);
        }
    }
}
