# Model Catalog

Search the Coolhand model and pricing catalog and read one model's full record. Read-only. **No API key
is needed**, but anonymous callers are limited to 1 request per minute per IP.

```java
ModelCatalogService catalog = new ModelCatalogService();   // anonymous, unless COOLHAND_API_KEY is set

List<JsonNode> models = catalog.searchModels(SearchModelsParams.builder()
        .sourceApi("openai").capability("vision", "function_calling").sort("per_input_cost asc").build());
List<JsonNode> all = catalog.searchModels(SearchModelsParams.NONE);   // every model, deprecated ones included
JsonNode model = catalog.getModel("openai-gpt-4o");                    // pricing, tiers, history

// Every row of the list carries its `slug`, so a search result feeds straight into getModel
// (with a private key; see the rate limit below for anonymous callers):
JsonNode first = models.get(0);
JsonNode full = catalog.getModel(first.get("slug").asText());
```

`Coolhand` has the same two methods and sends its own key, which lifts the limit only if it is the
private key. On `ModelCatalogService` both also have `...Async` variants returning a `CompletableFuture`.

- **Filters.** `sourceApi`, `provider`, `model` (substring) and `modelType` are trimmed and sent as
  `q[source_api_eq]`, `q[provider_eq]`, `q[model_cont]` and `q[model_type_eq]`; `sort` as `q[s]`.
  `capability`, `inputModality` and `outputModality` are lists sent comma-joined; `capability` accepts only
  `function_calling`, `structured_output`, `reasoning`, `vision`, `streaming` and `caching` (anything else is a `400`). Blank values are
  dropped.
- **Booleans.** `availableForBakeoff` and `includeDeprecated` are sent when set, including `false`.
  `availableForBakeoff(true)` keeps only models available for bake-offs and `false` only those that are
  not. The server includes deprecated models by default; `includeDeprecated(false)` hides retired ones
  (past their deprecation date).
- **Any other filter.** `predicate(name, value)` sends `q[<name>]=<value>` for any Ransack field the
  endpoint exposes (`per_input_cost`, `context_window`, `weights_access`, `deprecated_at`, ...), e.g.
  `predicate("per_input_cost_lteq", 1)`. The value must be a string, number or boolean (a list or other
  object throws `IllegalArgumentException`, as does a blank name). A named filter wins over a predicate that
  sets the same key.
- **No pagination.** The list endpoint returns every match as a bare array, so `searchModels` returns
  a `List<JsonNode>`, not a `Page`. Each row includes the model's `slug`, the argument `getModel` takes.
- **Rate limit.** Anonymous callers get 1 request per minute per IP; beyond that the server answers
  `429` ("Rate limit exceeded. Maximum 1 request per minute."). Only your **private** API key lifts the
  limit; a public API key does not (it is meant to be published, so it cannot prove identity). The limit
  is shared by `searchModels` and `getModel`, so an anonymous search followed by a `getModel` within the
  minute gets a `429`. The whole catalog comes back in one call, so cache the result instead of calling
  repeatedly.
- A key (the config's, else `COOLHAND_API_KEY`) is sent as `X-API-Key`; an invalid key is a `401`. To
  stay anonymous with the variable set, pass an empty key:
  `new ModelCatalogService(ServiceConfig.builder().apiKey("").build())`.
- An unknown filter throws `CoolhandHttpException` 400; `429` when the anonymous limit is exceeded; `404`
  for an unknown slug. A blank slug (or `.`/`..`) throws `IllegalArgumentException` before any request.
