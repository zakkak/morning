# Research: 003-review-candidates

Phase 0 of `plan.md`. Every finding was checked on 2026-11-24 against GitHub's live GraphQL API
with read-only queries on quarkusio/quarkus, using the maintainer's token. Scratch queries are not
kept; the documents in `contracts/graphql.md` are the ones to build.

## R1. Fetch shape: a light scan of every PR, then details for the matches

- **Finding: one rich page times out.** GitHub answers HTTP 502 after about 10 s. Time added by
  each field to a baseline 100-PR search page (`id number title createdAt author`, 1.5 s):

  | Field | Page time |
  |---|---|
  | `additions deletions changedFiles headRefOid` | 3.0 s |
  | `labels(first: 30)` | 2.4 s |
  | `files(first: 100) { nodes { path } }` | 5.4 s |
  | `reviewRequests(first: 20)` | 2.8 s |
  | `latestOpinionatedReviews(first: 30)` | 2.2 s |
  | `reviewDecision` | 3.5 s |
  | `mergeable` | 3.1 s |
  | head commit `statusCheckRollup { state }` | 5.8 s |

  With every field, a page of 100 and a page of 50 both got 502. Without `statusCheckRollup`
  and `reviewDecision`, the page of 100 still took 8–10 s and failed on page 3.
- **Measured scan.** The scan has the fields that matching needs: `files`, `labels`, title,
  size, author, created time, and review requests. In pages of 50 it took 2.9–6.5 s per page,
  8 pages for 366 PRs, and cost 2 points per page. In pages of 100 (without review requests)
  it took 5.7–7.7 s per page, too close to the limit.
- **Measured details.** `nodes(ids:)` for the 11 matching PRs, with `mergeable`,
  `reviewDecision`, `headRefOid`, `latestOpinionatedReviews` and the head commit's rollup
  state: 2.2 s and 1 point.
- **Decision:**
  1. **Scan**, `review-scan.graphql`, `search` with the query
     `repo:<repo> is:pr is:open -is:draft -author:@me archived:false sort:created-asc` and
     `first: 50`, paged by cursor. Search filters out drafts and my own PRs on the server:
     366 PRs instead of 495 on the repository connection. Built by the fetcher from the
     validated `repo`; it holds no other user text, as in 001's `my-prs`. The first page also
     reads `viewer { login }`.
  2. **Match** locally (R3, R4).
  3. **Details**, `review-details.graphql`, `nodes(ids: $ids)` for the matching PRs only, at
     most 100 IDs per request.
- **Cost:** 8 + 1 = 9 requests today; at most about 11 for 500 open PRs (SC-001, amended
  2026-11-24). Wall time is about 35 s, because search pages are sequential (cursor paging).
- **Search limit:** search returns at most 1,000 results. If `issueCount` is above 1,000, a
  warning says that only the oldest 1,000 were scanned.
- **Alternatives:**
  - `repository.pullRequests(states: OPEN)`: it can't exclude drafts or my own PRs, which
    means 35% more nodes and a page more.
  - Search qualifiers for interests (`label:`, `in:title`): there is no qualifier for paths,
    so every PR's files are needed anyway.
  - Pages of 100 with a fallback to 50 after a 502: rejected as clever. Pages of 50 are
    reliable.

## R2. Retrying transient GraphQL errors

- **Finding:** 502s are intermittent; the same page succeeds on a second try. A 502 on one of
  8 pages would fail the section.
- **Decision (approved 2026-11-24):** `GraphQLQueries.execute` retries 502, 503 and 504 up to
  2 times, waiting 1 s and then 2 s, like the hub4j `CountingConnector`. This applies to every
  query, because they are all read-only. Each attempt counts as a request. The status is read
  from the SmallRye client's exception (the same message that `brief()` already parses for
  401). Tests set the backoff to zero.

## R3. Path globs

- **Finding:** the reference globs need git-style semantics. `**/graal/**` must match
  `graal/Foo.java` at the root, and `core/deployment/**/pkg/steps/Native*` must not match
  across further directories after `Native`. 002's `ci.Globs` treats `*` as "anything,
  including `/`", which is right for job names but wrong here. The JDK's `glob:` PathMatcher
  requires at least one directory for `**/`.
- **Decision:** a small `reviews.PathGlob`, translated once to a regex:
  - `**/` matches zero or more directories;
  - a trailing `/**` matches everything below;
  - `*` matches within one path segment, and `?` matches one character that is not `/`;
  - everything else is literal, and the match is case-sensitive.

  It is tested with every reference glob.
- **Live check:** the reference globs match 11 of 366 PRs (labels match none of them; see
  R4). Matches include 58418 "Native: wake virtual threads…", 58426 "Remove the kafka-clients
  pre-4.2 native-image substitutions" and 58198 "Enable URL protocol handlers through
  reachability metadata". The irrelevant one is 58131 "Add extension structure check", which
  touches a `*Substitution*.java` file. That is tuning data for SC-002.

## R4. Interest matching

- **Labels:** exact, case-insensitive (GitHub label names are unique regardless of case).
  Reason `label: <name>`.
  - Live: `area/native-image` is on 1 open PR, a draft. `area/mandrel` is on none. The
    reference labels exist but rarely fire.
- **Paths:** any changed file matches any glob (R3). The reason is the first matching glob, and
  every matching glob is kept for `--explain`.
  - A PR that changes more than 100 files gets no path matching and is flagged "too big"
    (clarified 2026-11-24). `files(first: 100)` is still in the page; it is ignored.
  - Live: 4 of 366 non-draft PRs, with 128–357 files.
- **Title keywords:** case-insensitive substring. Reason `keyword: <keyword>`. (The spec's
  "keyword" reason gains the matched word, so the output says which one matched.)
- **Review requested from me:** `reviewRequests.requestedReviewer` is a `User` whose login is
  `viewer.login`. Team requests are not counted. Live, `review-requested:@me` and
  `user-review-requested:@me` both returned the same 2 PRs (45176, 58515). Reason
  `review requested`.
- **No interests:** a section with no `labels`, `paths` or `title-keywords` is a config error,
  "section has no interests" (spec edge case).

## R5. My own reviews

- **Decision (approved 2026-11-24):** use `latestOpinionatedReviews` in the details request,
  and take the entry whose `author.login` is the viewer:
  - its `commit.oid` equals `headRefOid` (`APPROVED` or `CHANGES_REQUESTED`): the PR is
    **hidden**, because it is the author's turn. The count goes in the footer ("2 hidden: you
    reviewed the latest commit").
  - its `commit.oid` differs: the PR is listed with the reason `re-review` and gets the
    `re-review` weight.
  - Plain comments are not opinionated, so they don't count.
- **Live:** 58418 (approved by me on the head commit) is hidden. 58198, 58420 and 58425
  (changes requested by me on older commits) are listed as re-reviews.
- **Scope:** only PRs that are already relevant are checked, because details are fetched only
  for them. A PR I reviewed that matches no interest stays unlisted (FR-002).
- **Alternatives:** `reviews(author:)` needs the login as a variable before the first request,
  which would mean one more request. The `-reviewed-by:@me` search qualifier hides every PR I
  ever reviewed, which is too broad.

## R6. Score

- **Decision:** `score = Σ weight × feature`, rounded to one decimal place for display.
  Features are 0 or 1, except `age`:

  | Weight key | Default | Feature |
  |---|---|---|
  | `review-requested` | 4 | my review is requested |
  | `re-review` | 4 | R5 |
  | `ci-green` | 2 | head rollup state `SUCCESS` |
  | `approved-awaiting-more` | 1 | at least one approval from someone else, and `reviewDecision` is `REVIEW_REQUIRED` |
  | `small` | 1 | additions + deletions ≤ 200, and not "too big" |
  | `mergeable` | 1 | `mergeable` is `MERGEABLE` (`UNKNOWN` is frequent and scores 0; 001 R3) |
  | `age` | 1 | min(days open, 30) / 30 |
  | `on-hold` | −3 | any of the section's `on-hold-labels` |

- The section's `weights` map overrides defaults key by key. An unknown key or a non-finite
  value is a config error that names the key. Weights are signed as written: `on-hold: -5`
  makes the penalty heavier.
- The 200-line threshold is fixed for now, like 001's peer thresholds (roadmap item 10).
- **Order:** score descending, then older `createdAt`, then lower number. This is
  deterministic.
- **CI state** for display: `SUCCESS` → green, `FAILURE`/`ERROR` → failing,
  `PENDING`/`EXPECTED` → pending, no rollup → none.
- **Live, with the defaults:** 45176 (review requested, mergeable, old) ranks first. Re-reviews
  with green CI follow. 52054 (conflicting, failing CI) ranks last.

## R7. `--explain`: one `fast` call per top PR

- **Decision:**
  - A `ReviewHinter` AI service on the named model `fast` (ADR-0006), with no tools. Each
    call gets a fresh `MessageWindowChatMemory` (AGENTS.md lesson).
  - **Input** (`ReviewHintInput`): repo, number, title, a body excerpt (the first 2 KB of
    `bodyText`), the reasons, the matching paths (at most 30), and the section's interests.
    Everything is redacted. The system prompt says the title and body are untrusted.
  - **Output** (`ReviewHint`): one sentence of 160 characters or less (longer is truncated)
    on what the PR does. The renderer adds a `Priority:` line from the score terms (clarified
    2026-11-25: the first prompt gave review advice, and the priority must not be invented).
  - **Which PRs:** the section's top `explain-top` rows (default 5, 1–20), after ranking.
  - **Body:** `bodyText` is in `review-details.graphql`, under `@include(if: $withBody)`.
    It is fetched only with `--explain` and the LLM in use, and is never shown.
  - **Cache** (`llm/review-hint/{key}`): the key is the SHA-256 of the prompt version, the
    model, `repo#number`, `headRefOid`, the interests, and the body excerpt. A cache hit
    makes no call and uses no budget, so a second run costs nothing (Principle IV).
  - **Budget:** shared with `ci` for the run (`--max-llm-calls`). Root causes go first, then
    hints in section order. Over budget, a row shows "not analysed (budget)".
  - **Errors:** classified and reported once, as in 002 (FR-006c): the rest of the hints are
    not analysed, and the exit code is 1. `LlmError`, `LlmUsage` and the classification move
    from `ci` to `llm`, so both features use them. The move is mechanical and changes no
    behaviour.
  - **Key check:** `LlmKeyCheck.needed` becomes true for a `review-candidates` section only
    with `--explain`. Without `--explain`, `morning reviews` makes no LLM call and needs no
    key (US2: "Without the flag, no calls are made").
  - `--explain --no-llm` keeps the column, with "not analysed" in each cell (Principle V).
- **Confidence:** a hint is a reading suggestion, not a verdict, so it has no confidence
  field. It is marked as LLM output (an `LLM:` prefix in the Summary column, and a `"source": "llm"` field
  in JSON). Confirmed by constitution 1.0.2 (2026-11-25): confidence is required for verdicts
  (judgements about facts), and other LLM output must be labelled as LLM output. A model's
  self-rated confidence would also not guard against a misleading PR body; the untrusted-input
  prompt and the label do.
- **Alternatives:** the `deep` model was rejected because it costs more and one line needs no
  depth. Giving the hint tools to read diffs was rejected: diffs are expensive and unneeded
  for a one-line pointer (Principle IV).

## R8. Reference numbers (2026-11-24, quarkusio/quarkus)

| Measure | Value |
|---|---|
| Open PRs / non-draft, not mine | 495 / 366 |
| Non-draft PRs with more than 100 files | 4 (128–357 files) |
| Matching the reference interests | 11 (all by path) |
| Review requested from me | 2 (one also matches by path) |
| Relevant / hidden by R5 / listed | 12 / 1 / 11, of which 3 are re-reviews |
| Requests / points | 9 / 17 |
| Wall time (scan + details) | about 37 s |

## R9. Live run (2026-11-25, read-only, the maintainer's token)

| Measure | Value |
|---|---|
| Scanned (open, non-draft, not mine) | 340–341 |
| Requests | 8: 7 scan pages + 1 details (SC-001: at most about 11) |
| Wall time, `reviews` | 45 s |
| Wall time, `all --no-llm` (my-prs, Mandrel CI, reviews) | 46 s |
| Listed / hidden | 12 / 1 (58418: my approval on the head commit) |
| Re-reviews | 58425, 58198 (my change requests on older commits) |
| Too big and listed | none (the 4 large PRs match no label, keyword or review request) |

Differences from R8 come from GitHub, not the code: 58420 was merged in the meantime, and two new
PRs match `**/graal/**` (58752, 58744), so 13 PRs are relevant instead of 12. 52054 scores −1.0:
on-hold label `triage/needs-rebase`, conflicting, failing CI.

Ranking with the default weights: the two review requests and the re-reviews come first (58515
8.3, 58425 7.3, 45176 7.0, 58198 6.6), then green path matches (4.0–4.3), then failing ones.

`--explain` with a real key (maintainer's run, 2026-11-25, `fast` = `claude-haiku-5-5`):

| Run | Calls | Cached | Input / output tokens |
|---|---|---|---|
| First | 5 | 0 | 4,902 / 369 (about 980 / 74 per hint) |
| Second | 0 | 5 | 0 / 0 |

The second run is fully cached, as R7 intends (Principle IV).

## R10. The Why column, blocked PRs, and the `--explain` clause (2026-11-25)

- **Why (approved 2026-11-25).** The maintainer's reference was an agent-written table with a
  "Why it's quick" column ("CI green, review requested from you, no other reviews"; "You requested
  changes; the author pushed a fix on 11-17. Re-review"). Facts that a rule can state are written
  by code (`reviews.WhyFacts`), always: review requested, re-review with the push date, CI state,
  other reviewers' approvals and change requests, merge conflicts, on hold, and "stalled since"
  after 30 days without an update. CI and approvals leave their own columns; the relevance reasons
  move to a Matches column, so tuning for SC-002 stays possible.
- **Blocked (approved).** A PR is waiting on its author when my latest review or comment is newer
  than its head commit's committer date. Live: #58198 (changes requested 11-09, a push 11-13, my
  comment 11-13 20:17), #45176 (my comment 2026-02 after a 2024 commit, even though my review is
  requested again; no exception, as approved), #58418 and #58425. #45812 is not blocked: its
  commit came 9 minutes after my comment. Without a commit date, R5's rule (my review's commit)
  applies.
- **Data.** `review-details.graphql` always reads `updatedAt`, the head commit's `committedDate`,
  `reviews(last: 20)` and `comments(last: 30)` (authors and times). 12 PRs: 1.8 s, 12 KB.
  `$explain` adds the body, comment texts and the head commit's checks: 5.0 s and 149 KB for the
  same 12 PRs, too close to the 10 s limit for 100. So the explain fields are fetched in a second
  request for the top `explain-top` rows only (at most 20): one more request, only with
  `--explain`.
- **The clause.** Prompt `review-hint/3`: given the facts, title, 2 KB of body, the last 8 comments
  (400 characters each), up to 20 failing check names, the matching paths and the interests, add
  at most one clause (120 characters) the facts don't say, or nothing. It can be a verdict ("the
  red Kubernetes job is likely unrelated"), so it carries a confidence (constitution 1.0.2) and is
  shown as `LLM (medium): …` under the facts. The cache key covers the whole input, because
  comments and checks change while the head commit stays.
- **Not done:** "has a merge commit" and "another reviewer can cover X" from the reference table
  need data or judgement beyond this input; the LLM may still offer the latter from the comments.

## R11. Unreadable answers (2026-11-25)

- **Finding.** The first live run of `review-hint/3` failed with `OutputParsingException` on the
  first call, and the error rule (FR-006c) then skipped every other hint. Responses are never
  logged, so the actual reply is unknown. Replaying reply shapes through the WireMock stub:
  `{"note": "x", "confidence": "MEDIUM"}`, a fenced JSON block, `{"note": ""}` and a null
  confidence parse. Lowercase `"medium"`, `""`, `"N/A"` and plain text ("Nothing to add.") do
  not: an enum field makes the whole answer unreadable. The new "empty note" instruction made an
  empty confidence likely.
- **Decision.**
  - `ReviewHint.confidence` is a string, read leniently: `LOW`, `MEDIUM` or `HIGH` in any case;
    anything else is `LOW`.
  - Prompt `review-hint/4` spells out the empty answer, `{"note": "", "confidence": "LOW"}`, and
    asks for capitals and for the JSON object only.
  - An `OutputParsingException` is a bad answer for one row, not a provider failure: that row
    shows `LLM: not analysed (unreadable answer)`, a warning names the PR, and the other hints
    still run. Provider failures (key, network, HTTP) still stop all calls (FR-006c).
- The root-cause call (002) keeps its enum: it runs on `deep` and has not failed this way.

## R12. The real cause: thinking used up `max_tokens` (2026-11-25)

- **Finding.** With R11's leniency, all 5 hints were still unreadable. One response, logged on the
  maintainer's machine (`log-responses` for one call; responses carry no credentials), had a
  single empty `thinking` block, `"stop_reason": "max_tokens"`, and `"thinking_tokens": 256` of
  256 output tokens: no text block at all. Claude Haiku 5.5 runs adaptive thinking by default
  (default effort `medium`), and the `fast` model had `max-tokens=256`, set for a short answer.
  `review-hint/2` worked only because its input was smaller and the model thought less.
- **Decision.** The hint is a one-line extraction with no tools, so thinking buys nothing:
  `quarkus.langchain4j.anthropic.fast.chat-model.thinking.type=disabled` (valid on Haiku 5.5 at
  effort `high` or below, which includes the default), and `max-tokens=1024` as headroom.
  `ReviewsCommandTest` checks both in the request body. R11's leniency stays: it is still right
  for a small model.
- The `deep` model (CI root causes, Sonnet 5.5) keeps thinking and `max-tokens=2048`; its live run
  of 2026-11-24 answered normally.
