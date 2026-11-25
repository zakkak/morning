# Data model: 003-review-candidates

Records only (AGENTS.md conventions). Package `net.zakkak.morning.reviews` unless stated.
Fields map to `contracts/graphql.md`; scoring is defined in research R6.

## Configuration (`config.ReviewCandidatesSection`, extended)

| Field | Type | Rules |
|---|---|---|
| `name` | String | optional; default `review-candidates <repo>` |
| `repo` | String | required, `owner/name` |
| `labels` | List\<String\> | optional; case-insensitive exact match |
| `paths` | List\<String\> | optional; `PathGlob` syntax (R3); each must compile |
| `title-keywords` | List\<String\> | optional; case-insensitive substring; blank entries rejected |
| `on-hold-labels` | List\<String\> | optional |
| `weights` | Map\<String, Double\> | optional; keys from `Weights.KEYS`; values finite |
| `explain-top` | Integer | optional, default 5, 1–20 (**new**) |
| `related-repos` | List\<String\> | parsed, unused in 003 (the hint call has no tools) |

Validation (`ConfigLoader`, before any API call): at least one of `labels`, `paths`,
`title-keywords` is non-empty, else `…: section has no interests`; unknown weight key:
`….weights.<key>: unknown weight; expected one of: …`.

## Fetch records

```java
/** One PR from a scan page (review-scan.graphql). */
record ScannedPr(String id, int number, String title, String url, Instant createdAt,
        String author, int additions, int deletions, int changedFiles,
        List<String> labels, List<String> paths,           // paths: at most the first 100
        List<String> requestedUsers) {}                     // User logins only, no teams

record Scan(String viewer, int total, List<ScannedPr> prs) {}   // total: search issueCount

/** One PR from review-details.graphql. */
record PrDetails(String id, Mergeable mergeable, ReviewDecision reviewDecision,
        String headOid, RollupState rollup,                 // rollup null: no checks
        List<OpinionatedReview> latestReviews, String bodyText) {}  // bodyText null unless requested

record OpinionatedReview(String author, ReviewState state, String commitOid) {}
enum ReviewState { APPROVED, CHANGES_REQUESTED }           // others are not opinionated; dropped
```

`Mergeable`, `ReviewDecision` and `RollupState` are reused from `prs` (001).

## Analysis records

```java
record Reason(Kind kind, String detail) {                    // detail: label, glob or keyword
    enum Kind { REVIEW_REQUESTED, RE_REVIEW, LABEL, PATH, KEYWORD }
}

/** A relevant PR before details: the output of InterestMatcher. */
record Match(ScannedPr pr, List<Reason> reasons, List<String> matchingPaths, boolean tooBig) {}

/** The output of MyReviews (research R5): hidden, or the reasons with RE_REVIEW inserted. */
record Verdict(boolean hidden, List<Reason> reasons, int approvals) {}   // nested in MyReviews

enum CiState { GREEN, FAILING, PENDING, NONE }

record ScoreTerm(String weight, double value) {}            // e.g. ("ci-green", 2.0); non-zero terms only

record Candidate(ScannedPr pr, PrDetails details, List<Reason> reasons, List<String> matchingPaths,
        boolean tooBig, CiState ci, int approvals,          // approvals: by others, latest opinionated
        double score, List<ScoreTerm> terms, Hint hint) {}  // hint null: --explain not given

record Hint(State state, String text) {
    enum State { ANALYSED, CACHED, NOT_ANALYSED, BUDGET, LLM_ERROR }
}

record ReviewCandidatesReport(String section, String repo, Instant generatedAt,
        int scanned, List<Candidate> candidates, int hiddenReviewed,
        LlmUsage llm, int graphqlRequests, List<String> warnings) {}
```

- `Weights` is a record of the eight weights (R6), plus `Weights.of(Map<String, Double>)`
  which overlays a section's map on the defaults.
- `reasons` order: `REVIEW_REQUESTED`, `RE_REVIEW`, then `LABEL`, `PATH`, `KEYWORD` in config
  order. `RE_REVIEW` is added after details (R5).

## LLM records (package `llm`)

```java
record ReviewHintInput(String repo, int number, String title, String bodyExcerpt,
        List<String> reasons, List<String> matchingPaths, Interests interests) {}
record Interests(List<String> labels, List<String> paths, List<String> titleKeywords) {}

record ReviewHint(@Description("One line, at most 160 characters: what to look at first") String note) {}
```

`LlmError` and `LlmUsage` move from `ci` to `llm` unchanged (R7).

## Cache

| Kind | Path | Value |
|---|---|---|
| `REVIEW_HINT` | `llm/review-hint/{sha256}.json` | `HintEntry(inputHash, note, model, inputTokens, outputTokens, savedAt)` |

No saved state: every run scans afresh. Pruning (30 days) is unchanged.

## Flow

```
ScannedPr* ──InterestMatcher──► Match* ──details──► PrDetails*
     │                                                  │
     └────────────── MyReviews (hide / re-review) ◄──────┘
                         │
                     Scorer ──► Candidate* (sorted) ──ReviewHintService (top explain-top)──► report
```

## Changes of 2026-11-25 (research R10)

- `PrDetails` gains `updatedAt`, `headCommittedAt`, `activity` (`Activity(author, kind REVIEW|COMMENT,
  at, text)`) and `failingChecks`; `bodyText`, comment texts and `failingChecks` are filled only by
  the `$explain` request.
- `MyReviews.Verdict(blocked, reasons, approvals, mine)`: `blocked` is the reason a PR waits on
  its author, or null.
- `Blocked(number, title, url, reason)`; `ReviewCandidatesReport` gains `viewer` and `blocked`
  (replacing `hiddenReviewed`, which JSON still reports as `blocked.size()`).
- `Candidate` gains `why` (the facts of `reviews.WhyFacts`).
- `Hint(state, text, confidence)`; `ReviewHint(note, confidence)`; `ReviewHintInput` gains
  `reviewer`, `facts`, `failingChecks` and `comments` (`HintComment(author, date, text)`) and drops
  `reasons`; `HintEntry` gains `confidence`.
