# Contract: `--format json` output for `ci`

Schema `morning.ci-status/1`: one document per section, streamed like `morning.my-prs/1`.
Changes are additive only.

```json
{
  "schema": "morning.ci-status/1",
  "section": "Mandrel CI",
  "repo": "graalvm/mandrel",
  "generatedAt": "2026-11-16T07:30:00Z",
  "window": { "from": "2026-11-15T08:02:11Z", "to": "2026-11-16T07:30:00Z" },
  "groups": [
    {
      "workflow": "Nightly", "workflowPath": ".github/workflows/nightly.yml",
      "branch": "default", "event": "schedule",
      "run": { "id": 19412000000, "number": 1412, "url": "…", "attempt": 1 },
      "previousRun": { "id": 19400000000, "number": 1411, "url": "…" },
      "failures": [
        {
          "jobs": [ { "id": 132267461989, "name": "Q main G 25 latest / Q IT Main", "url": "…" } ],
          "novelty": "SEEN_BEFORE",
          "signature": "3f1c…",
          "tracked": [
            {
              "issue": { "ref": "graalvm/mandrel#898", "url": "…" },
              "knownIssues": [
                { "ref": "quarkusio/quarkus#58136", "url": "…", "title": "…", "kind": "ISSUE",
                  "status": "FIX_IN_PROGRESS",
                  "linkedPrs": [ { "ref": "quarkusio/quarkus#58138", "state": "OPEN", "closes": true } ] }
              ]
            }
          ],
          "rootCause": {
            "state": "ANALYSED", "source": "FRESH",
            "matchedIssue": "quarkusio/quarkus#58136",
            "text": "…", "confidence": "MEDIUM"
          }
        }
      ],
      "cancelledJobs": 0
    }
  ],
  "green": [ { "workflow": "Repo Sync", "branch": "default", "runUrl": "…" } ],
  "cancelled": [ { "workflow": "Bi-weekly", "branch": "default", "runUrl": "…", "cancelledJobs": 4 } ],
  "llm": { "calls": 1, "cachedHits": 1, "skippedBudget": 0, "inputTokens": 14210, "outputTokens": 512,
           "error": null },
  "apiRequests": { "rest": 23, "graphql": 2 },
  "warnings": []
}
```

- **Enum values:**
  - `novelty`: `NEW`, `SEEN_BEFORE`, `SEEN_BEFORE_DIFFERENT`.
  - `status`: the `KnownIssueStatus` values in `data-model.md`.
  - `rootCause.state`: the `RootCauseState` values; `source`: `FRESH`, `CACHED`,
    `MATCHED_PREVIOUS`.
  - `rootCause.matchedIssue`, `text` and `confidence` are present only when `state` is
    `ANALYSED`.
- **Optional fields:** `signature` is absent when the log is unavailable; `previousRun` is
  absent when there is none.
- **Token usage:** `llm` is always present; with `--no-llm` every count is 0.
- **LLM error:** `llm.error` is null, or `{ "kind": "KEY_REJECTED" | "UNREACHABLE" | "REQUEST_FAILED", "detail": "…" }`.
- **No secrets:** no token, key or raw log appears in the output; excerpts are not included.
