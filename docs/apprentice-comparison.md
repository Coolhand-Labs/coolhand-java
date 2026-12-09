# Comparing a Squishling Apprentice With Its Ruby Implementation

`getApprenticeComparison()` compares a Squishling method run in apprentice mode (an LLM shadowing the
Ruby implementation, the champion, which still answers every call) with the champion, using what
people did with the champion's answers. It is read-only.

**Auth:** requires your **private** API key. The public key is refused with a `401`.

```java
ApprenticeComparison result = coolhand.getApprenticeComparison(ApprenticeComparisonParams.builder()
        .workloadId("xwjm0lgsdmy4")
        .category(ApprenticeComparison.Category.UNRESOLVED_DISAGREEMENT)
        .per(50)
        .build());
result.summary().comparison().verdict(); // INSUFFICIENT_DATA, NO_DIFFERENCE, APPRENTICE_BETTER or CHAMPION_BETTER
```

`getApprenticeComparison()` with no argument uses the defaults. `ApprenticeComparisonService` also has
`getApprenticeComparisonAsync`, returning a `CompletableFuture`.

| Option | Type | Notes |
|---|---|---|
| `workloadId` | `String` | Workload hashid. An unknown workload is a `422`. |
| `since` | `Instant` or `String` | Start of the window. Default: 30 days before `until`. |
| `until` | `Instant` or `String` | End of the window. Default: now. `since` must be before `until`, at most 180 days apart. |
| `category` | `ApprenticeComparison.Category` or `String` | Filters `examples` only; `summary` is unaffected. `unresolved_disagreement` examples come highest apprentice confidence first, the rest newest first. An unknown `String` value is a `422`. |
| `answerKey` | `String` | The answer field compared. Default: the first field ending in `_id`. |
| `page` | `int` | Page of `examples`. |
| `per` | `int` | Examples per page (default 25, max 100). Sent as `per`. |

Only the options you set are sent. An `Instant` is sent as ISO-8601 UTC; a `String` is passed through for
the server to validate.

## Return value

An `ApprenticeComparison`:

- `summary()`: `answerKey`, `window`, `calls`, `callsWithoutAnswerKey`, `agreementRate`,
  `disagreements`, `labelCoverage`, `truncated` (the server's call cap was hit, so the summary covers
  only the newest calls in the window), `counts` (calls per category), `comparison` (the server's paired
  exact sign test: `apprenticeRight`, `championRight`, `legacyApprenticeRight`, `decisive`,
  `minDecisive`, `pValue`, `verdict`), and the open-ended `byChampionAnswer` and `byApprenticeConfidence`
  breakdowns as `JsonNode`. The verdict is computed by the server, never by the SDK.
- `examples()`: one page of calls (`logId`, `callId`, `createdAt`, `category`, `agree`,
  `apprenticeAnswer`, `championAnswer`, `apprenticeConfidence`, `humanAnswer`, `evidence`,
  `humanFeedbackId`). Nullable fields are `null` when absent.
- `pagination()`: read from the `X-Page`/`X-Per-Page`/`X-Total-Count`/`X-Total-Pages` headers, which
  count `examples`, not the summary.

A window with no apprentice calls is a normal result with `summary().calls()` of `0` and no examples.
A body that does not match the API definition (a missing field, an unknown category or verdict) throws a
`CoolhandException`.

## Errors

Throws a `CoolhandHttpException` on a non-2xx response, with the HTTP status on `status()`:

| Status | When |
|---|---|
| `401` | No API key, an invalid key, or the public key |
| `422` | Unknown `category` or `workloadId`, or a bad window |
| `504` | The comparison timed out. Shorten the window or pass `workloadId` |

The message holds the first 2000 characters of the body with your API key masked.
