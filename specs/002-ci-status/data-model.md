# Data model: 002-ci-status

All types are Java records (AGENTS.md). Packages:

- `config`: configuration;
- `github.actions`: hub4j fetchers (records only cross the package boundary);
- `ci`: analysis;
- `llm`: the LLM boundary;
- `cache`: cache and state.

## Configuration (`config`)

### `CiStatusSection`: changed

This is a breaking change to the YAML; see research R4 and `contracts/config.md`.

| Field | Type | Rule |
|---|---|---|
| `name` | String | default `ci-status <repo>` |
| `repo` | String | required, `owner/name` |
| `branches`, `workflows`, `events` | List<String> | optional globs; `workflows` matches the name or the file path |
| `includeForkPrs` | Boolean | default false |
| `tracking` | `Tracking` | optional; absent means strategy `none` |
| `relatedRepos` | List<String> | `owner/name`; widens the LLM tool allowlist only |

### `Tracking` (replaces `{strategy, issueKeys}`)

| Field | Type | Rule |
|---|---|---|
| `strategy` | `NONE` \| `WORKFLOW_INPUTS` | required |
| `inputsJob` | String | optional substring naming the job whose log prints the inputs. If absent, or not found under the prefix, the failed job's own log is read |
| `issues` | List<`TrackedIssueKey`> | required and non-empty for `workflow-inputs`; must be absent for `none` |

### `TrackedIssueKey`

| Field | Type | Rule |
|---|---|---|
| `key` | String | required; a logged input name, for example `issue-number` |
| `repo` | String | `owner/name`; mutually exclusive with `repoKey` |
| `repoKey` | String | a logged input holding `owner/name`. Neither field given: the section's `repo` |
| `jobs` | List<String> | substrings of the job name; absent means every failed job under the prefix |

### `LlmSettings`: unchanged

It has `enabled` and `maxCalls`. `--max-llm-calls` overrides `maxCalls`, and `--no-llm`
overrides `enabled`.

## Fetched data (`github.actions`, `ci`)

These records are built from hub4j objects inside `github.actions`, so hub4j types never
leak out of that package.

- `WorkflowRun(long id, long workflowId, String workflowName, String workflowPath,
  String branch, String event, String headSha, String headRepo, String conclusion,
  int attempt, Instant createdAt, Instant updatedAt, String url)`
- `Job(long id, long runId, String name, String conclusion, String url)`
- `JobLog(long jobId, Optional<String> text, LogStatus status)`. `LogStatus` is `OK`,
  or `EXPIRED` (410 or 404). Logs are processed as a stream line by line, so size needs no limit.

## Analysis (`ci`)

| Record | Fields | Notes |
|---|---|---|
| `GroupKey` | `workflowId`, `branch` | grouping identity (R2) |
| `RunGroup` | `section`, `key`, `workflowName`, `latest` (WorkflowRun), `previous` (Optional<WorkflowRun>), `failed` (List<JobFailure>), `cancelledJobs` (int) | `failed` empty and `cancelledJobs` 0 → green footer; `failed` empty and `cancelledJobs` > 0 → "cancelled" footer |
| `JobFailure` | `jobs` (List<Job>, collapsed siblings, at least 1), `prefix`, `normalisedName`, `signature` (Optional<FailureSignature>), `novelty`, `tracked` (List<TrackedIssue>), `rootCause` (RootCause) | one output row |
| `Novelty` | enum `NEW`, `SEEN_BEFORE`, `SEEN_BEFORE_DIFFERENT` | FR-002b |
| `FailureSignature` | `hash` (hex SHA-256), `excerpt` (String, ≤ 32 KB), `normalisedLines` (List<String>) | empty when the log is unavailable and nothing is cached |
| `TrackedIssue` | `ref` (IssueRef), `knownIssues` (List<KnownIssue>), `warning` (Optional<String>) | from the `workflow-inputs` strategy |
| `IssueRef` | `repo`, `number`, `url` | `toString()` gives `owner/repo#N` |
| `KnownIssue` | `ref`, `title`, `kind` (ISSUE \| PR), `state`, `stateReason`, `assignees`, `linkedPrs` (List<LinkedPr>), `status` (KnownIssueStatus) | |
| `LinkedPr` | `ref`, `state` (OPEN \| CLOSED \| MERGED), `closes` (boolean) | from `closedByPullRequestsReferences` (`closes` = true) or cross-references (false) |
| `KnownIssueStatus` | enum `FIXED`, `CLOSED_NOT_PLANNED`, `FIX_IN_PROGRESS`, `BEING_WORKED_ON`, `NEEDS_OWNER`, `PR_OPEN`, `PR_MERGED`, `PR_CLOSED` | rules in research R6; the `PR_*` values are for references that are PRs |
| `RootCause` | `state` (RootCauseState), `verdict` (Optional<CiRootCauseVerdict>), `source` (FRESH \| CACHED \| MATCHED_PREVIOUS) | |
| `RootCauseState` | enum `ANALYSED`, `NOT_ANALYSED` (`--no-llm`), `NOT_ANALYSED_BUDGET`, `NOT_ANALYSED_LLM_ERROR`, `LOG_UNAVAILABLE` | display strings are in `contracts/cli.md` |
| `CiStatusReport` | `section`, `repo`, `window` (from, to), `groups` (List<RunGroup>, failing ones only), `green` (List<GroupSummary>), `cancelled` (List<GroupSummary>), `llm` (LlmUsage), `warnings`, `apiRequests` (rest, graphql) | implements `render.SectionReport` |
| `GroupSummary` | `workflowName`, `branch`, `runUrl`, `cancelledJobs` | |
| `LlmUsage` | `calls`, `cachedHits`, `skippedBudget`, `inputTokens`, `outputTokens` | Principle IV report |
| `LlmError` | `kind` (`KEY_REJECTED` \| `UNREACHABLE` \| `REQUEST_FAILED`), `detail` (HTTP status or cause, never request or response bodies) | at most one per run; drives the stderr message and exit code 1 |

### State transitions

A `RootCause` is resolved in this order, and the first rule that applies wins:

1. No signature (log unavailable, nothing cached) → `LOG_UNAVAILABLE`. This comes first even with `--no-llm`: it is a fact about the data, and the spec's edge case marks such rows "log unavailable" (changed during implementation).
2. `--no-llm` or `llm.enabled: false` → `NOT_ANALYSED`.
3. The signature hash has a cached verdict, from the same signature in the previous run,
   another group, or another section → `ANALYSED` with source `CACHED`, or
   `MATCHED_PREVIOUS`.
4. The run's budget is spent, with priority by novelty (FR-006a) → `NOT_ANALYSED_BUDGET`.
5. An LLM error earlier in the run (key rejected, provider unreachable, or request failed)
   → `NOT_ANALYSED_LLM_ERROR`. The error itself is reported as an `LlmError` record, and the
   run exits with code 1. A section with such rows does not update `state.json` (research R8). A *missing* key never gets here: it stops the run before any API
   call (research R9).
6. Otherwise one call is made → `ANALYSED` with source `FRESH`, and the result is cached.

## LLM (`llm`)

| Record | Fields |
|---|---|
| `CiRootCauseInput` | `workflow`, `branch`, `jobNames`, `excerpt` (redacted), `candidates` (List<CandidateIssue>) |
| `CandidateIssue` | `ref` (String), `title`, `status` |
| `CiRootCauseVerdict` | `matchedIssue` (String, nullable; must be one of the candidates' `ref`s), `rootCause` (String, at most 3 sentences), `confidence` (LOW \| MEDIUM \| HIGH) |
| `ToolScope` | `allowedRepos` (Set<String>), `jobIds` (Set<Long>), `remainingCalls` (mutable counter, starts at 5), `runRemaining` (shared run-wide counter, 5 × the LLM call budget) |

The LLM never receives a token: `CiTools` holds only a `ReadOnlyGitHubGateway` and a
`ToolScope`.

## Cache (`cache`)

`CacheStore` stores the files listed in research R8:

- `ExcerptEntry(jobId, jobName, runId, excerpt, signatureHash, savedAt)`
- `InputsEntry(jobId, Map<String,String> values, savedAt)`
- `SignatureEntry(hash, excerpt, seenIn (List<Sighting>), matchedIssue)`, with
  `Sighting(section, runId, jobName, date)`
- `VerdictEntry(inputHash, CiRootCauseVerdict, model, inputTokens, outputTokens, savedAt)`
- `State(Map<String, Instant> lastSuccess)`
