# Architecture

> **Status: target design, implemented.** Features 001 (US1, US2, US3), 002, 003, 004 and 005 are
> implemented: see the "Implemented" column. Each feature updates this file when it lands, so the
> column always reflects the code. Reasons for
> decisions live in [ADRs](adr/). Binding rules live in the
> [constitution](../.specify/memory/constitution.md).

## Overview

```
morning <command>            config.yaml ──► MorningConfig (Jackson YAML records) ──► sections
   │
   ▼  (for each configured section of the command's type)
fetch (deterministic) ──► analyse (rules + optional isolated LLM calls) ──► render
   │                          │                                               │
   ├─ GraphQLQueries          ├─ rule engines per command                     ├─ tty (wrapped tables, OSC-8 links)
   └─ hub4j (Actions, diffs)  └─ AI services (fast/deep) + LlmToolbox         ├─ md
                                   └─ ReadOnlyGitHubGateway                    └─ json
```

Every command runs the configured sections of its type (ADR-0008). Each section is a
pipeline that produces plain Java records. Every command saves each section's `--format json`
document; `summary` reads those, so it does not fetch again (spec 004).

| Component | Responsibility | ADR | Implemented |
|---|---|---|---|
| Picocli commands | `all`, `ci`, `prs`, `reviews`, `summary`; common options | 0002 | all five: `prs` (001), `ci` (002), `reviews` and `--explain` (003), `summary` and `all` with the summary (004); all common options |
| `MorningConfig` | Jackson YAML into records, polymorphic on `type`, with Bean Validation and a secret-value check; validates before any API call | 0008, 0009 | yes; all four types parse and run |
| `GitHubCredentials` | Token from `GITHUB_TOKEN`, then `GH_TOKEN`, then `gh auth token`; injected only into the two GitHub clients | 0003 | yes, both clients (002) |
| `GraphQLQueries` | Runs named `src/main/resources/graphql/*.graphql` documents; rejects mutations and subscriptions; retries 502/503/504 twice | 0004 | yes (001; retry 003) |
| hub4j fetchers | Actions runs, jobs and logs; PR diffs | 0004 | `github.actions.ActionsFetcher`: runs, jobs, logs (002); a job by ID and one PR file's diff (001 US2) |
| `ReadOnlyGitHubGateway` + `CiTools` / `PrTools` | The LLM's read-only tools, with allowlists, caps and budgets | 0003 | yes: `CiTools` for CI root causes (002), `PrTools.getPrDiff` for relatedness verdicts (001 US2) |
| AI services | Named models `fast` and `deep`, structured outputs | 0006 | `deep`, for CI root causes (002) and the summary ranking (004); `fast`, for review hints (003) and relatedness verdicts (001 US2) |
| Redaction filter | Strips token-like strings from any text sent to the LLM | 0003 | `SecretPatterns.redact` (002) |
| Cache | `~/.cache/morning/`, keyed per section | 0008 | yes (002) |
| Table renderer | Wraps cells to the terminal width in display columns; OSC-8 links on a TTY, markdown links with `--format md`; colours and status symbols on a TTY | — | yes (001); display width, colours and symbols (006) |
| Native executable | Mandrel build; reflection registered at 11 JSON roots; GraphQL documents and prompts included | 0011 | yes (005) |

## CLI

```
morning                 # alias for `morning all`
morning all             # every configured section, in config order, then summary
morning ci              # ci-status sections                 (specs/002-ci-status)
morning prs             # my-prs sections                    (specs/001-my-prs)
morning reviews         # review-candidates sections         (specs/003-review-candidates)
morning summary         # summary section                    (specs/004-daily-summary)

Common options:
  --config=<path>       default ~/.config/morning/config.yaml
  --section=<name>      run only the named section(s); repeatable
  --no-llm              skip all LLM calls
  --format=tty|md|json  default tty when stdout is a TTY
  --width=N             override terminal width
  --refresh             ignore cache
  --max-llm-calls=N     hard budget per run (default 30; 15 before 001 US2)
  --since=<time>        (ci) override the run window: ISO time, date, or 24h/3d
  --explain             (reviews) one short LLM clause, with confidence, under each top PR's Why facts
```

## GitHub access (ADR-0004)

**GraphQL by default. hub4j only for what GraphQL does not expose.**

| Data | Client | How |
|---|---|---|
| My open PRs, reviews, checks | GraphQL | `my-prs.graphql`: `search` (org filters as `org:`/`-org:` qualifiers), `reviewDecision`, the head commit's `statusCheckRollup`. `contexts` are paged with `pr-checks-page.graphql` when there are more than 100 checks. |
| Base-branch checks, earlier attempts, other people's PRs | GraphQL | Only when some check fails. `base-history.graphql`, one request per distinct base branch of a failing PR: `node(id: $refId)` → the last 30 base commits with their checks (one branch can take 7 s; all of them in one request went past GitHub's limit). A failed request leaves "fails on base" out for that branch, with a note. `attempts-and-peers.graphql`, one request: `nodes(ids: $prIds)` → `checkSuites { checkRuns(filterBy: {checkType: ALL}) }` on each failing PR's head commit; `nodes(ids: $repoIds)` → the 30 most recently updated open PRs, only for repos where I have no other PR on that base (rule C). |
| Tracking-issue comments and latest reopen | GraphQL | `tracking-issues.graphql`: 20 fixed alias slots (`@skip`), `comments(last: 30)` plus `timelineItems(last: 1, REOPENED_EVENT)` |
| Linked issue status | GraphQL | `issue-status.graphql`: 50 fixed alias slots, `issueOrPullRequest`: `state`, `stateReason`, `assignees`, `closedByPullRequestsReferences(includeClosedPrs: true)`, cross-references (best effort) |
| LLM tools: issue, search, file | GraphQL | `tool-issue.graphql`, `tool-search-issues.graphql`, `tool-file.graphql`; values as variables |
| Review candidates: scan (per configured repo) | GraphQL | `review-scan.graphql`: `search` (`repo:… is:pr is:open -is:draft -author:@me`, oldest first), 50 per page: labels, `files(first: 100){path}`, size, created time, user review requests, `viewer.login`. Richer pages time out on GitHub (HTTP 502 after about 10 s; 003 research R1). |
| Review candidates: details (matching PRs only) | GraphQL | `review-details.graphql`: `nodes(ids:)`, at most 100 per request: `mergeable`, `reviewDecision`, `updatedAt`, `headRefOid`, `latestOpinionatedReviews`, the last reviews and comments (authors, times), the head commit's date and rollup state. With `--explain`, a second request for the top rows adds `bodyText`, comment texts and check contexts (`@include(if: $explain)`; 003 research R10). |
| Workflow runs (filtered), jobs, job logs | hub4j | `GHRepository.queryWorkflowRuns()` (`created`, or `branch` + `status`), `GHWorkflowRun.listJobs()`, `GHWorkflowJob.downloadLogs()`; workflow paths through `getWorkflow(id)`, only for the `workflows` filter. A wrapping connector counts requests and retries 502/503/504 twice. |
| PR file diff | hub4j | `getPullRequest(n).listFiles()` → `getPatch()`, only through the `getPrDiff` tool (001 US2) |
| My PRs' failing Actions jobs (001 US2) | hub4j | `GHRepository.getWorkflowJob(id)` (the check run's `databaseId`, 64-bit in practice), then `downloadLogs()`; only with the LLM in use, only when the excerpt is not cached |
| My PRs' changed files and non-Actions check texts (001 US2) | GraphQL | `pr-relatedness.graphql`: `nodes(ids:)` → `changedFiles`, `files(first: 100)`; check runs' `title`, `summary`, `text`; one request, only for PRs that get a call |

## LLM boundary (ADR-0003, ADR-0006)

- **Calls.** Each call is independent, single-purpose and returns a structured record:

  | Call | Model | Input | Output |
  |---|---|---|---|
  | CI root cause, for unmatched signatures only | `deep` | job and workflow names, log excerpt (about 8k tokens or less), candidate known issues (number, title, state, two-line summary) | `{ matchedIssue, isNew, rootCause (3 sentences at most), confidence }` |
  | PR failure relatedness (001 US2), one per (PR, failure signature) the rules leave unclassified; first in the budget | `fast` | repo, number, title, base, changed files with line counts (100), the checks sharing the signature, the failure excerpt (32 KB) or a non-Actions check's text | `{ related, confidence, reason }` as strings, normalised in code; shown as `related (high) [n]` with the reason under `Verdicts (LLM):` |
  | Review hint (`--explain`), top `explain-top` rows per section; no tools | `fast` | the Why facts, title, body excerpt (2 KB), last 8 comments, failing checks (20), matching paths (30), the section's interests | `{ note, confidence }`: one clause of 120 characters or less that the facts don't say, shown as `LLM (<confidence>): …` under the facts |
  | Summary ranking (004), one per run at most, last in the budget; no tools | `deep` | the rule items: id, category, ref, title, state, one-line reason (no links, no logs; about 3k tokens or less) | `{ items: [{ id, why }] }`; titles and links are rendered from our own items, and unranked items are listed; labelled as LLM output, no confidence (a priority order is not a verdict) |

- **Tools** (`CiTools` → `ReadOnlyGitHubGateway`, built per analysis; contracts in `specs/002-ci-status/contracts/llm.md`):

  | Tool | Backend | Allowlist |
  |---|---|---|
  | `moreLog(jobId, fromLine, toLine)` | hub4j | job IDs fetched in this run |
  | `getPrDiff(path)` | hub4j | the PR under analysis, only its listed files; 1 call per analysis |
  | `getIssue(repo, number)`, `searchIssues(repo, query)`, `getFile(repo, sha, path)` | GraphQL named queries; values passed as variables | the section's `repo` plus its `related-repos` (CI, reviews); the PR's own repo (PRs) |

- **Limits.** At most 5 tool calls per root-cause analysis, and 5 × the run's LLM call budget
  across the run; `getPrDiff` at most once per relatedness analysis. Over budget, a tool returns
  "budget exhausted". Output is capped and redacted.
- **Budget order.** One budget per run (`--max-llm-calls`, `llm.max-calls`, default 30):
  relatedness verdicts first, then CI root causes, then review hints, then the summary; each step
  gets what the earlier ones left. After a provider error no later step calls the LLM.
- **Independence.** Each analysis gets a fresh chat memory. Without one, quarkus-langchain4j's
  default memory carries earlier analyses into later calls.
- **Key and errors.** The key's presence is checked before any API call when the run needs
  the LLM (exit code 2); its value is never read by our code. A rejected key, an unreachable
  provider or another failure is reported once with its own message; no further calls are
  made, the tables are still printed, and the exit code is 1.
- **Configuration.**
  ```properties
  quarkus.langchain4j.fast.chat-model.provider=anthropic
  quarkus.langchain4j.anthropic.fast.chat-model.model-name=claude-haiku-5-5
  quarkus.langchain4j.anthropic.fast.chat-model.thinking.type=disabled   # 003 research R12
  quarkus.langchain4j.anthropic.fast.chat-model.max-tokens=1024
  quarkus.langchain4j.deep.chat-model.provider=anthropic
  quarkus.langchain4j.anthropic.deep.chat-model.model-name=claude-sonnet-5-5
  quarkus.langchain4j.anthropic.deep.chat-model.max-tokens=4096   # thinking headroom (004 research R5)
  ```
  The LLM key is read from `QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY` only. The named models
  reference `quarkus.langchain4j.anthropic.api-key`, whose placeholder default `unset` only
  lets the app start without a key. `chat-model.provider` is fixed at build time, so
  switching provider needs a rebuild (answering ADR-0006's open question).

## Configuration (ADR-0008)

`~/.config/morning/config.yaml`, or `--config`. It holds no secrets. The maintainer's
routine is in `examples/zakkak.yaml`.

| Section type | Key fields |
|---|---|
| `my-prs` | `include-orgs`, `exclude-orgs` |
| `ci-status` | `repo`, `branches`, `workflows`, `events`, `include-fork-prs`, `tracking.strategy` (`none` \| `workflow-inputs`), `tracking.inputs-job`, `tracking.issues` (`key`, `repo` \| `repo-key`, `jobs`; ADR-0009), `related-repos` |
| `review-candidates` | `repo`, `labels`, `paths` (git-style globs), `title-keywords`, `on-hold-labels`, `weights`, `explain-top`, `related-repos` (parsed, unused) |
| `summary` | `order` |
| top level `llm` | `max-calls`, `enabled` |

Every section also has an optional `name`, which defaults to the type plus the repo.
Section names key the cache and `--section`.

## CI status analysis (ADR-0005)

The `workflow-inputs` tracking strategy generalises graalvm/mandrel's convention (ADR-0009):

- `github-issue-updater.yml` runs `.github/quarkus-ecosystem-issue.java` after the
  Nightly, Weekly, Bi-weekly and Repo Sync workflows. It comments on long-lived tracking
  issues, reopens them on failure and closes them on success.
- The updater reads issue numbers from **logged** inputs (`  issue-number: 898` in the log of
  "Resolve Version and Generate Matrix"), not from the workflow YAML, and maps jobs to issues
  by job-name prefix (the first `" / "` segment) and job-name substrings. The IT issues live in
  `Karm/mandrel-integration-tests`. morning ports this logic; Mandrel's values live in
  `examples/zakkak.yaml`.

The pipeline, per `ci-status` section (`ci.CiStatusRunner`; specs/002-ci-status, research R2–R6):

1. **Window.** From `--since`, else the section's last successful run, else 24h ago. List runs
   created up to 24h before that and keep the completed ones updated inside the window. Drop
   runs from forks unless `include-fork-prs` is set, then apply the `branches`, `workflows`
   (name or path) and `events` globs.
2. **Group** by (`workflow_id`, branch): workflow names are not unique. Whole-run `cancelled`
   and `skipped` runs are ignored (pushes create skipped Nightly, Weekly and Bi-weekly runs);
   a group whose runs were all cancelled goes to the footer. For failing groups, find the
   previous run in the branch's completed runs (one listing per branch, up to 5 pages).
3. **Jobs.** A job has failed if its conclusion is `failure` or `timed_out`. `cancelled` is
   its own outcome, not a failure (as in 001). Green groups, and groups with only cancelled
   jobs, go to the footer.
4. **Excerpt and signature.** The updater's `processFailedJob` filter (markers plus 10 lines of
   context, at most 32 KB), applied after stripping ANSI escapes and timestamps. The signature
   is the SHA-256 of the normalised marker lines (times, durations, hashes, IDs, ports and paths
   replaced). Logs download at most 4 at a time; excerpts are cached by job ID, raw logs are
   kept in memory for the run only.
5. **New vs seen before.** Compare normalised job names with the previous run's failed jobs; a
   different signature makes it "seen before, different failure". Siblings with the same
   prefix, signature and novelty collapse into one row.
6. **Tracking issues** (`workflow-inputs` only). Read the configured keys from the inputs job's
   log under the same prefix, else from the failed job's own log; cached by job ID.
7. **Known issues.** Two requests per section: tracking-issue comments since the latest reopen
   (the current streak), then the status of every referenced issue or PR. References in code
   fences and `<details>`, comment anchors and other tracking issues are ignored. Status rules:
   FR-004 / research R6.
8. **Deterministic match.** A cached verdict for the signature (keyed by signature, prompt
   version and model) is reused, from the previous run, another group or another section.
9. **LLM root cause.** For the remaining signatures across all sections, in the order "new",
   "seen before, different failure", the rest, up to the budget; one call per signature.

## Review candidates analysis (spec 003)

Per `review-candidates` section (`reviews.ReviewCandidatesRunner`; specs/003-review-candidates):

1. **Scan** every open, non-draft PR not authored by me, in search pages of 50 (at most 1,000
   results; a warning says when there are more).
2. **Match** locally (research R3, R4): labels exactly, case-insensitive; `paths` as git-style
   globs (`reviews.PathGlob`: `**/` is zero or more directories, `*` stays within a segment);
   title keywords as case-insensitive substrings; a review request to me (users only, not teams).
   A PR with more than 100 changed files gets no path matching and is flagged "too big".
3. **Details** for the matching PRs only, at most 100 per request.
4. **My reviews** (R5, R10): when my latest review or comment is newer than the head commit, the
   PR waits on its author and goes to the "Blocked on their authors" footer line; my latest
   approval or change request on an older commit adds "re-review".
4a. **Why** (R10): facts written by code: review requested, re-review with the push date, CI,
   other reviews, conflicts, on hold, stalled (30 days).
5. **Score and sort** (R6): `Σ weight × feature`, shown with one decimal; then the older PR, then
   the lower number.

   | Weight | Default | Feature |
   |---|---|---|
   | `review-requested` | 4 | my review is requested |
   | `re-review` | 4 | step 4 |
   | `ci-green` | 2 | head rollup `SUCCESS` |
   | `approved-awaiting-more` | 1 | an approval by someone else, and `REVIEW_REQUIRED` |
   | `small` | 1 | additions + deletions ≤ 200, not too big |
   | `mergeable` | 1 | `MERGEABLE` |
   | `age` | 1 | min(days open, 30) / 30 |
   | `on-hold` | −3 | any `on-hold-labels` label |

6. **Hints** (`--explain`, R7, R10): one more details request for the top rows, then one clause
   per row, after the CI root causes, with what is left of the run's budget.

## Daily summary (spec 004)

`morning summary`, and the end of `morning all` when a `summary` section is configured
(`summary.SummaryBuilder`, `summary.SummaryService`; specs/004-daily-summary, research R2–R6):

1. **Read** the latest saved result of each configured section. A "From" line shows each one's
   time, age (past 24 hours), last failure, or "no results yet". No GitHub request, no token.
2. **Items** per category, in the section's `order`, with omitted categories after them in default
   order:

   | Category | From | Items |
   |---|---|---|
   | `changes-requested` | my-prs | PRs in the changes-requested group |
   | `my-ci-failures` | my-prs | PRs in the CI-failure group; reason: failing checks not classified as unrelated, nor judged "not related" with high confidence (001 US2) |
   | `new-ci-failures` | ci-status | failures that are new, then "seen before, different failure" |
   | `needs-owner` | ci-status | known issues with status "Needs owner", once each |
   | `reviews` | review-candidates | the top 5 candidates by score, with their Why facts; the rest counted |

3. **Rank** (LLM in use): one cached `deep` call over the item ids (see the LLM boundary).
   Otherwise, or when the ranking is unavailable, the rule list is the output.
4. **Total:** `LLM total: N calls (M cached); X input / Y output tokens` for the whole run (FR-004).

## Cache (`~/.cache/morning/`)

| Path | Content |
|---|---|
| `excerpts/{jobId}.json` | a failed job's excerpt and signature (raw logs are not kept: 2–4 MB each) |
| `inputs/{jobId}.json` | logged `key: value` inputs of a job |
| `signatures/{hash}.json` | excerpt, where the signature was seen |
| `llm/ci-root-cause/{key}.json` | LLM verdicts, with model and token counts |
| `llm/pr-relatedness/{key}.json` | relatedness verdicts, keyed by prompt version, model, PR, head commit and failure signature (001 US2) |
| `llm/review-hint/{key}.json` | review hints, keyed by prompt version, model, PR, head commit, interests and body excerpt |
| `results/{key}.json` | each section's latest `--format json` document and last failure, saved by every command; input to `summary`. `key` is a SHA-256 prefix of the section name. Not affected by `--refresh` |
| `llm/summary/{key}.json` | the summary ranking, keyed by prompt version, model and input |
| `state.json` | timestamp of each section's last successful run |

Entries older than 30 days are pruned on startup. `--refresh` ignores cached entries (not
`state.json`) and rewrites them. The root is `$XDG_CACHE_HOME/morning`, else
`~/.cache/morning`.

## Rendering

The table renderer is written in-house, about 150 lines, because the usual Java ASCII-table
libraries are unmaintained. It wraps cells to `--width` and grows rows vertically. It
emits OSC-8 hyperlinks on a TTY and markdown links with `--format md`. `--format json`
dumps the records.

- **Display width (006):** widths are terminal columns per grapheme cluster (`DisplayWidth`, JDK
  only: `\X`, `Character.isEmojiPresentation`, East Asian Wide ranges). Emoji and CJK count two,
  combining marks and control characters none. Long words split only between clusters.
- **Colour (006, `contracts/tty-output.md` in `specs/006-coloured-output/`):** views give cells,
  lines and footer lines a `Tone` (good, warn, bad, muted, heading). Only `TtyRenderer` and `Table`
  turn tones into SGR codes, and only when `TerminalInfo.colour()` holds: `--format tty`, stdout a
  terminal, `NO_COLOR` unset or empty, `TERM` not `dumb`. Codes, like links, wrap the visible text
  of each wrapped line after its width is known, and end before the border. Status cells get
  `✓ ✗ ●` in front, before widths are computed. `md`, `json` and `results/` never see tones.

## My-PRs analysis (spec 001)

1. **Fetch** (1 request, plus 1 per extra page of checks; if anything fails, 1 more plus 1 per
   distinct base branch of a failing PR): search, then paging, then attempts-and-peers and
   each base branch's history.
2. **Classify** each failing check, first match wins:
   - *unrelated (fails on base)*: the most recent of the last 30 base commits that
     finished a check with the same name failed it;
   - *likely unrelated (fails on other PRs)*: counting only results within 14 days of
     mine, it also fails on my other open PRs to the same base (at least 1, failures ≥
     passes), or, if I have none there, on other people's (at least 2, failures >
     passes);
   - *likely flaky*: an earlier attempt with that name on the head commit passed;
   - otherwise *not analysed*.

   Cancelled checks are shown, but are not failures (research R11).
2a. **Relatedness verdicts** (US2; LLM in use; `prs.RelatednessService`, research R12–R21): for
   the *not analysed* checks, the excerpt and signature (an Actions job's log, through 002's
   `excerpts/` cache; a non-Actions check's text), then one `fast` call per (PR, signature),
   cached. Expired logs show "not analysed (no log)"; over budget "not analysed (budget)"; an
   unreadable answer "not analysed (unreadable answer)" for that signature only.
3. **Group and sort**: changes requested, then CI failures not classified as unrelated,
   then the rest; oldest update first within a group. A "not related" verdict with high
   confidence counts as unrelated (research R19), here and in the summary. Derive actions.
4. **Render**: tty (box table, OSC-8 links) and md, with the `Verdicts (LLM):` list and the LLM
   line; or json (`morning.my-prs/1`, with `verdict` and `llm`).

## Native executable (spec 005, ADR-0011)

- `./mvnw package -Dnative` builds `target/morning-1.0.0-SNAPSHOT-runner` with Mandrel 25, locally
  or in Quarkus's builder container (`-Dquarkus.native.container-build=true`).
- **Reflection:** Jackson needs it for every record it reads or writes. The 11 types where JSON
  reading or writing starts carry `@RegisterForReflection(registerFullHierarchy = true)`, which
  registers everything reachable from them:
  - `ConfigFile` and the four section records;
  - `cache.Entries` and `cache.SavedResult`;
  - the four LLM `*Input` records.

  quarkus-langchain4j registers the LLM output records.
- **Resources:** `quarkus.native.resources.includes=graphql/**,prompts/**`.
- **TLS:** the executable carries the build JDK's CA certificates; a different trust store is
  passed at run time (`-Djavax.net.ssl.trustStore=…`), never by disabling verification.

## Known limitations

- `ci-status` with a fine-grained token: cross-reference events are not visible, so a PR that
  only *mentions* a known issue (without closing it) is not seen; such an issue may show
  "Being worked on" or "Needs owner" instead of "Fix in progress".
- `ci-status` reads at most the last 30 comments of a tracking issue; a longer streak gives a
  warning.
- hub4j maps event types it does not know (for example `dynamic`) to `unknown`.

- `review-candidates` scans at most 1,000 open PRs (GitHub search's limit), does not match paths
  of PRs with more than 100 changed files, and ignores team review requests.

- `my-prs` shows at most 50 PRs (one search page) and warns when there are more.
- Below about 92 columns the 7-column table is wider than the terminal: columns never
  shrink below 10 characters, and text is never truncated.
- Terminals that disagree with the usual width rules (some emoji drawn one column wide, or `●`
  and the box characters drawn wide in CJK-ambiguous mode) may still misalign. Box-drawing
  characters need a UTF-8 terminal; `--format md` avoids them.
- Fetched text (PR titles, job names, LLM reasons) is printed as it is: control characters,
  including escape sequences, are not stripped in `tty` or `md` output (006 research R9).

## Test strategy

- `@QuarkusTest` for beans, `@QuarkusMainTest` for the CLI end to end. GitHub is a local
  WireMock (`wiremock-standalone`) with hand-written fixtures in the recorded response
  shape; GraphQL requests are matched on `operationName`. hub4j's own WireMock recording
  approach is reused for Actions.
- Surefire sets `GITHUB_TOKEN` to a sentinel; tests assert it appears only in the
  `Authorization` header.
- AI services are mocked. Live tests are opt-in only (`-Dmorning.live=true`).
- ArchUnit (`ReadOnlyBoundaryTest`):
  - the SmallRye GraphQL client is confined to `GraphQLQueries` and its producer;
  - only the client producer reads `GitHubCredentials.token()`;
  - `org.kohsuke.github` is confined to `…github.actions`;
  - no other package uses an HTTP client;
  - no hub4j method outside a read-only **allowlist** is called (a new mutator fails the build);
  - only the two client producers read the GitHub token, and only `LlmKeyCheck` reads the
    environment map (for the LLM key's presence);
  - `…llm` reaches GitHub only through `…github.gateway`.
- The Anthropic Messages API is a WireMock stub too (`fixtures/ci-status/anthropic`); tests
  check that neither the GitHub token nor the LLM key sentinel appears in any output or
  request body.
- Native: every `@QuarkusMainTest` class has an empty `*IT` subclass
  (`@QuarkusMainIntegrationTest`), which `./mvnw verify -Dnative` runs against the executable.
  `ForwardTestProperties` passes the tests' `morning.*` properties to the launched binary, failsafe
  sets the same sentinels as surefire, and the ITs use the `test` profile. A missing registration
  fails them; the JVM tests cannot catch it (ADR-0011).
- A GraphQL schema test validates every `.graphql` file against a vendored
  `schema.docs.graphql`.
