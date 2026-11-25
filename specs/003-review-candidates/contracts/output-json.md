# Contract: `--format json` output for `reviews`

Schema `morning.review-candidates/1`: one document per section, streamed like
`morning.my-prs/1`. Changes are additive only.

```json
{
  "schema": "morning.review-candidates/1",
  "section": "Quarkus native-image reviews",
  "repo": "quarkusio/quarkus",
  "generatedAt": "2026-11-24T08:00:00Z",
  "scanned": 366,
  "candidates": [
    {
      "number": 58420, "title": "…", "url": "…", "author": "…",
      "createdAt": "2026-11-10T12:00:00Z",
      "reasons": [ { "kind": "RE_REVIEW", "detail": null },
                   { "kind": "PATH", "detail": "**/graal/**" } ],
      "matchingPaths": [ "extensions/netty/runtime/src/main/java/io/quarkus/netty/runtime/graal/NettySubstitutions.java" ],
      "size": { "additions": 40, "deletions": 210, "files": 6, "tooBig": false },
      "ci": "GREEN",
      "mergeable": "UNKNOWN",
      "reviewDecision": "CHANGES_REQUESTED",
      "approvals": 0,
      "why": [ "you requested changes; the author pushed on 11-17", "CI green", "no other reviews" ],
      "score": 7.0,
      "terms": [ { "weight": "re-review", "value": 4.0 }, { "weight": "ci-green", "value": 2.0 },
                 { "weight": "small", "value": 1.0 } ],
      "hint": { "state": "ANALYSED", "source": "llm", "text": "…", "confidence": "MEDIUM" }
    }
  ],
  "hiddenReviewed": 1,
  "blocked": [ { "number": 58198, "title": "…", "url": "…", "reason": "you requested changes" } ],
  "llm": { "calls": 5, "cachedHits": 0, "skippedBudget": 0, "inputTokens": 4100, "outputTokens": 210,
           "error": null },
  "apiRequests": { "graphql": 9 },
  "warnings": []
}
```

- `hint` is `null` without `--explain`, and for rows below `explain-top`.
- `llm` is `null` without `--explain`.
- `why` is written by code (research R10); `hint.text` is the LLM's clause, empty when it had nothing to add.
- `hiddenReviewed` is the length of `blocked` (kept for compatibility).
