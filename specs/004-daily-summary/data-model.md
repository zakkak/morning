# Data model: 004-daily-summary

Records only. Package `net.zakkak.morning.summary` unless stated.

## Saved results (`ResultStore`, research R2)

```java
record SavedResult(String section, String type, Instant savedAt, JsonNode document, LastError lastError) {}
record LastError(Instant at, String message) {}            // message: as printed on stderr, no secrets
```

File: `$cache/results/{sha256(section name)[0:32]}.json`. Written atomically (`CacheStore.write`).

## Summary

```java
enum Category { CHANGES_REQUESTED, MY_CI_FAILURES, NEW_CI_FAILURES, NEEDS_OWNER, REVIEWS }  // config.SummarySection.Category

record Item(String id, Category category, String section, String ref, String url, String title,
        String state, String reason) {}                        // id: i1, i2, … in rule order

record Source(String section, String type, Instant savedAt, LastError lastError) {}  // savedAt null: no results yet

record Ranked(Item item, String why) {}                       // why: LLM text, at most 120 characters

record SummaryReport(String section, Instant generatedAt, List<Source> sources, List<Item> items,
        List<Ranked> ranked,                                  // empty unless the LLM ranked the items
        List<Item> unranked,                                  // items the LLM left out
        String llmState,                                      // ANALYSED, CACHED, NOT_ANALYSED, BUDGET, LLM_ERROR, UNREADABLE
        LlmUsage llm, RunTotal runTotal, List<String> warnings) {}

record RunTotal(int calls, int cachedHits, long inputTokens, long outputTokens) {}
```

## LLM records (package `llm`)

```java
record SummaryInputItem(String id, String category, String ref, String title, String state, String reason) {}
record SummaryInput(List<SummaryInputItem> items) {}
record SummaryVerdict(List<SummaryVerdictItem> items) {}
record SummaryVerdictItem(String id, String why) {}            // strings only (003 R11)
```

## Cache

| Kind | Path | Value |
|---|---|---|
| (ResultStore) | `results/{key}.json` | `SavedResult` |
| `SUMMARY` | `llm/summary/{sha256}.json` | `SummaryEntry(inputHash, items [{id, why}], model, inputTokens, outputTokens, savedAt)` |
