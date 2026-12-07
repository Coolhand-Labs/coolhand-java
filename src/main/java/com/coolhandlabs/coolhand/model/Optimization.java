package com.coolhandlabs.coolhand.model;

import com.coolhandlabs.coolhand.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * One of Coolhand's recommendations for cheaper, faster or better prompts and workflows. See
 * {@code docs/optimizations.md}.
 *
 * <p>The first group is always sent; {@code category}, {@code complexity}, {@code impact},
 * {@code clientName}, {@code templateId}, {@code templateName} and {@code workloadName} may be
 * {@code null} (the server sent JSON null). Every {@link Optional} component is omitted by the server
 * when it does not apply and is empty then; none is ever filled in with a default. Enumerated values
 * are plain strings because the server may add new ones.
 *
 * @param id hashid
 * @param title title
 * @param status {@code draft}, {@code proposed}, {@code dismissed}, {@code completed} or {@code queued}
 * @param optimizationType {@code improvement}, {@code suggestion}, {@code setup}, {@code error_fix},
 *     {@code operational} or {@code wildcard_report}
 * @param category {@code cost_reduction}, {@code quality_improvement}, {@code maintenance},
 *     {@code feature_suggestion}, {@code best_practices}, {@code model_deprecation},
 *     {@code system_one_migration}, {@code task_decomposition} or {@code runtime_tool_install}; or {@code null}
 * @param complexity {@code low_complexity}, {@code medium_complexity} or {@code high_complexity}; or {@code null}
 * @param impact {@code low_impact}, {@code medium_impact} or {@code high_impact}; or {@code null}
 * @param clientName client name, or {@code null}
 * @param templateId template hashid, or {@code null}
 * @param templateName template name, or {@code null}
 * @param workloadName workload name, or {@code null}
 * @param createdAt ISO 8601 UTC creation time
 * @param optimizationThesis the thesis, when it has one
 * @param dismissalExplanation why it was dismissed, when an explanation was given
 * @param reasonCode {@code not_relevant}, {@code already_done}, {@code wrong_analysis},
 *     {@code insufficient_context}, {@code too_risky}, {@code not_now} or {@code other}, when recorded
 * @param dismissedBy who dismissed it, when a known person did
 * @param dismissedAt ISO 8601 UTC time, only while {@code status} is {@code dismissed}
 * @param reopenExplanation why it was reopened, once reopened
 * @param reopenedAt ISO 8601 UTC time it was reopened, once reopened
 * @param warnings what needs a reviewer's attention
 * @param prNumber linked pull or merge request number
 * @param prUrl linked pull or merge request URL
 * @param assignment who is working on it, for a proposed optimization someone has picked up
 * @param workItemUrl work item link, only while completed
 * @param completionNote completion note, when one exists
 * @param completedBy who completed it, when a known person did
 * @param completionSource only while {@code status} is {@code completed}: {@code detected} (seen in LLM
 *     traffic), {@code fixed_by_client} (an agent or person reported it, or the fix was found already
 *     merged in the client's repository), {@code merged_change_suggestion} (a Coolhand change suggestion
 *     was merged) or {@code manual}
 * @param completedAt ISO 8601 UTC time, only while {@code status} is {@code completed}
 * @param raw the full JSON record, so fields the server adds later stay reachable (a warning's own
 *     extra fields are only in {@code raw().get("warnings")})
 */
public record Optimization(String id, String title, String status, String optimizationType, String category,
        String complexity, String impact, String clientName, String templateId, String templateName,
        String workloadName, String createdAt, Optional<String> optimizationThesis,
        Optional<String> dismissalExplanation, Optional<String> reasonCode, Optional<OptimizationPerson> dismissedBy,
        Optional<String> dismissedAt, Optional<String> reopenExplanation, Optional<String> reopenedAt,
        Optional<List<OptimizationWarning>> warnings, Optional<Integer> prNumber, Optional<String> prUrl,
        Optional<OptimizationAssignment> assignment, Optional<String> workItemUrl, Optional<String> completionNote,
        Optional<OptimizationPerson> completedBy, Optional<String> completionSource, Optional<String> completedAt,
        JsonNode raw) {

    public static Optimization fromJson(JsonNode node) {
        return new Optimization(Json.text(node, "id"), Json.text(node, "title"), Json.text(node, "status"),
                Json.text(node, "optimization_type"), Json.text(node, "category"), Json.text(node, "complexity"),
                Json.text(node, "impact"), Json.text(node, "client_name"), Json.text(node, "template_id"),
                Json.text(node, "template_name"), Json.text(node, "workload_name"), Json.text(node, "created_at"),
                text(node, "optimization_thesis"), text(node, "dismissal_explanation"), text(node, "reason_code"),
                present(node, "dismissed_by").map(OptimizationPerson::fromJson), text(node, "dismissed_at"),
                text(node, "reopen_explanation"), text(node, "reopened_at"), warnings(node),
                present(node, "pr_number").filter(JsonNode::isIntegralNumber).map(JsonNode::intValue),
                text(node, "pr_url"), present(node, "assignment").map(OptimizationAssignment::fromJson),
                text(node, "work_item_url"), text(node, "completion_note"),
                present(node, "completed_by").map(OptimizationPerson::fromJson), text(node, "completion_source"),
                text(node, "completed_at"), node);
    }

    private static Optional<JsonNode> present(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? Optional.empty() : Optional.of(value);
    }

    private static Optional<String> text(JsonNode node, String field) {
        return Optional.ofNullable(Json.text(node, field));
    }

    private static Optional<List<OptimizationWarning>> warnings(JsonNode node) {
        return present(node, "warnings").filter(JsonNode::isArray).map(array -> {
            List<OptimizationWarning> out = new ArrayList<>(array.size());
            array.forEach(w -> out.add(OptimizationWarning.fromJson(w)));
            return List.copyOf(out);
        });
    }
}
