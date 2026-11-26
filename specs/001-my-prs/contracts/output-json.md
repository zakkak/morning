# Contract: `--format json` output for `prs`

A stable, versioned shape for scripting and for feature 004 (summary). Additive changes
only; breaking changes bump `schema`.

```json
{
  "schema": "morning.my-prs/1",
  "section": "My PRs",
  "generatedAt": "2026-11-13T07:30:00Z",
  "prs": [
    {
      "repo": "quarkusio/quarkus",
      "number": 48427,
      "title": "…",
      "url": "https://github.com/quarkusio/quarkus/pull/48427",
      "draft": false,
      "group": "CHANGES_REQUESTED",
      "reviewDecision": "CHANGES_REQUESTED",
      "mergeable": "UNKNOWN",
      "ci": "FAILURE",
      "failures": [
        { "check": "JVM Tests - JDK 21", "url": "…",
          "class": "UNRELATED_FAILS_ON_BASE", "evidence": "failed on base 1a2b3c4 (2026-11-12)",
          "verdict": { "state": "NOT_ANALYSED" } },
        { "check": "Native Tests - JDK 21", "url": "…", "class": "NOT_ANALYSED", "evidence": null,
          "verdict": { "state": "ANALYSED", "source": "FRESH", "related": "NOT_RELATED",
                       "confidence": "HIGH", "reason": "…", "signature": "e0bf292af488…", "ref": 1 } }
      ],
      "cancelled": ["Native Tests - JDK 21"],
      "actions": ["ADDRESS_REVIEW"],
      "updatedAt": "2026-10-01T12:00:00Z"
    }
  ],
  "apiRequests": 2,
  "warnings": [],
  "llm": { "calls": 1, "cachedHits": 0, "skippedBudget": 0, "inputTokens": 4210,
           "outputTokens": 96, "error": null }
}
```

- `class`: `UNRELATED_FAILS_ON_BASE`, `UNRELATED_FAILS_ON_OTHER_PRS`, `LIKELY_FLAKY` or
  `NOT_ANALYSED`.
- `cancelled`: names of cancelled checks. They are not failures (research R11).
- `warnings`: non-fatal notes, for example `"showing 50 of 63 open PRs"`.
- With several `my-prs` sections, one document is printed per section, one after another
  (`jq` reads such a stream directly).

US2 additions (plan of 2026-11-26; additive, `schema` stays `morning.my-prs/1`):

- `verdict` on every failure. `state`: `ANALYSED`, `NOT_ANALYSED`, `NOT_ANALYSED_BUDGET`,
  `NOT_ANALYSED_NO_LOG`, `NOT_ANALYSED_UNREADABLE` or `NOT_ANALYSED_LLM_ERROR`. Only when
  `ANALYSED`: `source` (`FRESH` or `CACHED`), `related` (`RELATED`, `NOT_RELATED`, `UNSURE`),
  `confidence` (`LOW`, `MEDIUM`, `HIGH`), `reason`, `signature` (hash) and `ref` (the number in
  the `Verdicts (LLM):` list; checks sharing a signature share it).
- `group` and `actions` take a `NOT_RELATED` + `HIGH` verdict as unrelated (FR-004, research R19).
- `llm`: the section's LLM use, as in `morning.ci-status/1`; `null` when the LLM was not used.
