# Data model: Native executable

No new data. The feature changes how existing types reach the native image.

## Registration roots

The types where JSON reading or writing starts. Everything reachable from them (fields, record
components, generic type arguments, nested classes) is registered with them (research R2).

| Root | Read or written by | Reaches |
|---|---|---|
| `config.ConfigFile` | `ConfigLoader` | `MorningConfig`, `LlmSettings` |
| `config.MyPrsSection` | config (`@JsonSubTypes`) | its fields |
| `config.CiStatusSection` | config | `Tracking`, `Strategy`, `TrackedIssueKey` |
| `config.ReviewCandidatesSection` | config | its fields |
| `config.SummarySection` | config | `Category` |
| `cache.Entries` | `CacheStore` | every `*Entry`, `Sighting` |
| `cache.SavedResult` | `ResultStore` | `LastError` |
| `llm.CiRootCauseInput` | root-cause prompt and cache key | its components |
| `llm.ReviewHintInput` | hint prompt and cache key | `Interests`, `CandidateIssue`, `HintComment` |
| `llm.SummaryInput` | summary prompt and cache key | `SummaryInputItem` |
| `llm.PrRelatednessInput` | relatedness prompt and cache key | `ChangedFile` |

LLM outputs (`CiRootCauseVerdict`, `ReviewHint`, `SummaryVerdict`, `PrRelatednessVerdict`) are
registered by quarkus-langchain4j as AI-service return types.

## Resources

| Pattern | Read by |
|---|---|
| `graphql/**` | `GraphQLQueries` |
| `prompts/**` | the four LLM analysts |
