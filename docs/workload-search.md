# Workload Search

List workloads (the groups of templates that make up one task or agent), optionally with a
cost/performance rollup computed like the dashboard's (private API key).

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
- Each row also carries `slug` (a name-based, per-client unique, case-insensitive identifier; `null`
  until the server has backfilled the row) and `url` (the canonical dashboard URL, e.g.
  `https://coolhandlabs.com/c/<client>/workloads/Super-Agent`, ending in the hashid while `slug` is
  `null`). Rows are `JsonNode`s, so read them as `row.path("slug")` and `row.path("url")`: both may be
  absent against a server that predates them.
- `422` for a malformed metrics window, `504` when an aggregate exceeds the statement timeout.
- Creating and renaming by key: `coolhand.upsertWorkload(...)`, see
  [declared-workloads.md](declared-workloads.md#creating-and-renaming-explicitly).

## Get one workload by hashid or slug

```java
JsonNode byHashid = coolhand.getWorkload("a1b2c3");
JsonNode bySlug = coolhand.getWorkload("Super-Agent");   // matched case-insensitively

String url = bySlug.path("url").asText(null);            // dashboard link, absent on older servers
String slug = bySlug.path("slug").asText(null);          // null until the row is backfilled
```

- `getWorkload` (and `WorkloadService.getWorkloadAsync`) wraps `GET /api/v2/workloads/{id}` and
  sends the argument as the path segment as given (percent-encoded); it does no slug generation
  or lookup of its own. A null or blank id throws `IllegalArgumentException` before any request.
- The result has the same fields as a list row. An archived or system workload is returned like any other.
- An unknown id, or one owned by another client, is a `CoolhandHttpException` with status `404`; `401`
  for a missing or public key.
- A slug is derived from the name and **changes when the workload is renamed**, so store the
  hashid. The write path stays keyed on `external_key` (`upsertWorkload`); a slug is never sent on a write.
