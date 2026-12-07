# Reading Optimizations

An optimization is one of Coolhand's recommendations for cheaper, faster or better prompts and
workflows. `listOptimizations` and `getOptimization` are read-only; linking feedback to an
optimization is separate, see [feedback-links.md](feedback-links.md).

Both need your **private** API key (the public key is a `401`). The client comes from the key, so
there is no client id parameter.

```java
Page<Optimization> page = coolhand.listOptimizations(ListOptimizationsParams.builder()
        .status("completed").category("cost_reduction").sortBy("created_at_desc").page(1).per(25).build());
Optimization o = page.items().get(0);
o.completionSource().ifPresent(source -> System.out.println(o.title() + " completed via " + source));

OptimizationDetail detail = coolhand.getOptimization(o.id());
detail.agentInstructions().ifPresent(System.out::println);   // markdown brief, only while proposed
```

## `listOptimizations(params)`

Returns a `Page<Optimization>`; its `pagination()` is read from the `X-Page`, `X-Per-Page`,
`X-Total-Count` and `X-Total-Pages` response headers, as for the other lists. All filters are optional
and unset ones are not sent. `ListOptimizationsParams.NONE` (or `null`) sends none.

| Field | Values |
|---|---|
| `status` | `draft`, `proposed`, `dismissed`, `completed`, `queued` |
| `optimizationType` | `improvement`, `suggestion`, `setup`, `error_fix`, `operational`, `wildcard_report` |
| `category` | `cost_reduction`, `quality_improvement`, `maintenance`, `feature_suggestion`, `best_practices`, `model_deprecation`, `system_one_migration`, `task_decomposition`, `runtime_tool_install` |
| `templateId` | only optimizations on this template (hashid) |
| `workloadId` | only optimizations on templates in this workload (hashid) |
| `optimizationId` | only this optimization (hashid) |
| `search` | case-insensitive substring of the title, analysis or plan |
| `daysBack` | created (or reopened) within this many days |
| `sortBy` | `impact_desc` (default, highest impact first), `complexity_asc`, `created_at_desc` |
| `page`, `per` | 1-based page; page size (default 25, max 100) |

## `getOptimization(id)`

Returns an `OptimizationDetail`: the `optimization()` as in a list, plus `agentInstructions()`, present
only while its status is `proposed`. A blank id or a bare `.`/`..` throws `IllegalArgumentException`
before any request; any other id is percent-encoded as one path segment.

## Fields

Always present: `id`, `title`, `status`, `optimizationType`, `createdAt` (ISO 8601 UTC). These may be
`null`: `category`, `complexity` (`low_complexity`, `medium_complexity`, `high_complexity`), `impact`
(`low_impact`, `medium_impact`, `high_impact`), `clientName`, `templateId`, `templateName`,
`workloadName`. Enumerated values are plain strings because the server may add new ones. `raw()` holds
the full JSON record.

Every other field is an `Optional`, empty when the server omits it (it never sends `null` for these):

| Field | Present when |
|---|---|
| `optimizationThesis` | it has one |
| `dismissalExplanation`, `reasonCode`, `dismissedBy` | dismissed with an explanation, a reason (`not_relevant`, `already_done`, `wrong_analysis`, `insufficient_context`, `too_risky`, `not_now`, `other`), or by a known person |
| `dismissedAt` | status is `dismissed` |
| `reopenExplanation`, `reopenedAt` | it was reopened once |
| `warnings` | something needs a reviewer's attention; see below |
| `prNumber`, `prUrl` | a pull or merge request is linked |
| `assignment` | a proposed optimization someone says they are working on; a `stale()` one has gone unresolved for 7 days or more |
| `completionNote`, `completedBy` | a completion note exists, or a known person completed it |
| `workItemUrl` | status is `completed` and one was recorded |
| `completionSource` | status is `completed`: `detected` (seen in LLM traffic), `fixed_by_client` (an agent or person reported it, or the fix was found already merged in your repository), `merged_change_suggestion` (a Coolhand change suggestion was merged), `manual` |
| `completedAt` | status is `completed` |

`dismissedBy`, `completedBy` and `assignment().assignedTo()` are an `OptimizationPerson` with `name()`
and `type()` (`user` or `coolhand`). A warning always has `kind()`, `message()` and `createdAt()`; its
other `Optional` fields depend on the kind (`cross_workload_link`: `reason`, `feedbackIds`,
`feedbackWorkloadIds`; `pr_closed_unmerged`: `prUrl`), and new kinds can appear.

## Errors

Both methods throw `CoolhandHttpException` with `status()`: `401` (missing, invalid or public key),
`404` (unknown id, or an `optimizationId`/`templateId`/`workloadId` that is not your client's, which
looks the same as not existing), `422` (invalid `sortBy`, `status`, `optimizationType`, `category` or
`daysBack`) and `504` (the query timed out; retryable, narrow the filters). A network failure or a body
that is not the expected JSON throws `CoolhandException`. The `...Async` variants on
`OptimizationService` complete exceptionally the same way.
