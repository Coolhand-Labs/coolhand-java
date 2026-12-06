# Workload Search

List workloads (the groups of templates that make up one task or agent), optionally with a
cost/performance rollup computed like the dashboard's, or fetch one by its hashid with
`getWorkload(id)` (private API key).

```java
Page<JsonNode> page = coolhand.searchWorkloads(SearchWorkloadsParams.builder()
        .search("triage")
        .includeArchived(false)
        .includeSystem(false)
        .includeTemplates(true)
        .metrics(MetricsWindow.include(true).withDaysBack(7))
        .build());
```

- Query parameters: `search`, `include_archived`, `include_system`, `include_templates`,
  `include_metrics`, `days_back`, `since`, `until`, `page`, `per`; ordered by name.
- Each `id` is the workload hashid: the stable key, and what `workloadId` on template and log
  search expects.
- `422` for a malformed metrics window, `504` when an aggregate exceeds the statement timeout.
- Each row has `id`, `name`, `description`, `external_key`, `reporter`, `archived`, `system`,
  `merged`, `maturity` (`development`, `maturing`, `stable` or `dormant`; null until calculated),
  `maturity_override` (`development`, `maturing` or `stable`; wins over `maturity`),
  `archive_suggested`, `template_count`, `draft_template_count`, `log_count` and `last_activity`.
- Creating and renaming by key: `coolhand.upsertWorkload(...)`, see
  [declared-workloads.md](declared-workloads.md#creating-and-renaming-explicitly).

## Getting one workload

```java
JsonNode workload = coolhand.getWorkload("j35494sql6yd");
workload.get("name").asText();
```

`GET /api/v2/workloads/:id`. `id` is the workload hashid, the `id` from `searchWorkloads`. It returns
the same fields as a list row, without the list-only `metrics` and `templates`, and is not filtered
beyond ownership: archived and system workloads come back too. There is also
`getWorkloadAsync(id)` on `WorkloadService`.

A blank `id` or a bare `.`/`..` throws `IllegalArgumentException` before any request is made. A
non-2xx response throws `CoolhandHttpException` with the status: `401` for a missing, invalid or
public key, `404` when the id does not exist or belongs to another client (existence is not
disclosed), and `504` on a statement timeout, which is retryable as is since there is nothing to
narrow.
