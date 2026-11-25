# Contract: `--format json` output for `summary`

Schema `morning.summary/1`, one document, after the sections' documents. Changes are additive only.

```json
{
  "schema": "morning.summary/1",
  "section": "summary",
  "generatedAt": "2026-11-25T08:05:00Z",
  "sources": [ { "section": "Mandrel CI", "type": "ci-status", "savedAt": "2026-11-25T08:03:00Z",
                 "lastError": null } ],
  "items": [ { "id": "i1", "category": "CHANGES_REQUESTED", "section": "My PRs",
               "ref": "quarkusio/quarkus#58610", "url": "…", "title": "…", "state": "OPEN",
               "reason": "changes requested" } ],
  "ranked": [ { "id": "i1", "why": "…", "source": "llm" } ],
  "unranked": [ "i7" ],
  "llmState": "ANALYSED",
  "llm": { "calls": 1, "cachedHits": 0, "skippedBudget": 0, "inputTokens": 2140, "outputTokens": 410, "error": null },
  "runTotal": { "calls": 3, "cachedHits": 2, "inputTokens": 14900, "outputTokens": 1020 },
  "warnings": []
}
```

`ranked` is empty without the LLM. `llm` is null without the LLM.
