package com.coolhandlabs.coolhand.model;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Whether an experiment, and each of its fingerprints, should still run: what
 * {@code GET /api/v2/experiments/by_key/{key}} returns for the ingest key, and a subset of the
 * {@link Experiment} the private key gets, so it reads the same whichever key the SDK holds.
 *
 * @param key the experiment's key
 * @param status {@code running}, {@code concluded} or {@code cancelled}
 * @param startedAt when its traffic starts counting (ISO 8601 UTC)
 * @param evaluateAt when it concludes
 * @param endedAt when it ended, or {@code null}
 * @param revisions one per fingerprint, oldest first, each with its own {@code status} ({@code null} is
 *     read as empty; a null element is an {@link IllegalArgumentException})
 */
public record ExperimentStatusInfo(String key, String status, String startedAt, String evaluateAt, String endedAt,
        List<ExperimentRevision> revisions) {
    private static final Set<String> STATUSES = Set.of("running", "concluded", "cancelled");

    public ExperimentStatusInfo {
        revisions = Lists.copyWithoutNulls(revisions, "ExperimentStatusInfo: revisions");
    }

    /** Projects an ingest-key status body or a private-key detail body; empty if it is neither. */
    public static Optional<ExperimentStatusInfo> fromJson(JsonNode node) {
        if (node == null || !node.isObject() || !node.path("key").isTextual() || !isStatus(node.get("status"))
                || !node.path("started_at").isTextual() || !node.path("evaluate_at").isTextual()) {
            return Optional.empty();
        }
        List<ExperimentRevision> revisions = new ArrayList<>();
        for (JsonNode raw : node.path("revisions")) {
            if (!raw.isObject() || !raw.path("fingerprint").isTextual() || !isStatus(raw.get("status"))) {
                return Optional.empty();
            }
            revisions.add(ExperimentRevision.fromJson(raw));
        }
        return Optional.of(new ExperimentStatusInfo(node.get("key").asText(), node.get("status").asText(),
                node.get("started_at").asText(), node.get("evaluate_at").asText(), textOrNull(node.get("ended_at")),
                revisions));
    }

    private static boolean isStatus(JsonNode value) {
        return value != null && value.isTextual() && STATUSES.contains(value.asText());
    }

    private static String textOrNull(JsonNode value) {
        return value != null && value.isTextual() ? value.asText() : null;
    }
}
