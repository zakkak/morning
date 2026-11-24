# Research: 002-ci-status

Phase 0 of `plan.md`. Checked on 2026-11-16, against Maven Central, the Quarkus 3.40.1.2
platform BOMs, throwaway builds (JDK 25.0.4.1), the graalvm/mandrel sources at `57979a2`, and
GitHub's live REST and GraphQL APIs. All API calls were reads only: GETs and GraphQL
queries. Raw samples used to seed the fixtures were kept out of the repository; the
sanitised fixtures are created in the tasks.

## R1. Live shape of graalvm/mandrel CI (sizes the design)

7 days (`created>=2026-11-09`):

- **Runs:** 77, so one page of 100 is enough; 245 over 30 days, about 8 a day.
- **By workflow:** Issue Updater 27, Nightly 13, Weekly 9, Bi-weekly 9, Repo Sync 8,
  Mark stale 8, Mandrel-Quarkus tests 2, Dependabot 1.
- **By branch:** the default branch is literally named `default` (63 runs).
- **By event:** `workflow_run` 27, `schedule` 23, `push` 13, `pull_request` 13.
- **Forks:** 10 runs came from forks (`zakkak/mandrel`).
- **Conclusions:** success 44, failure 17, **skipped 12**, cancelled 4.
- **Whole-run `skipped` is routine.** Every push to `default` creates Nightly, Weekly and
  Bi-weekly runs whose jobs all skip (`if:` excludes pushes).
- **Workflow names are not unique.** "Mandrel-Quarkus tests" is the name of both
  `base.yml` and `mandrel.yml`.
- **Jobs per run:** Nightly 35, Weekly **192**, Bi-weekly 70. So the jobs list must be
  paged at 100 per page.
  - Seen conclusions: success, failure, skipped, cancelled (matrix siblings of a failed job).
    No `timed_out` in the sample.
  - Re-runs (`run_attempt > 1`): 2 of 245 runs.
  - The jobs endpoint sometimes returned HTTP 502, so requests need retries.
- **Job names:** `"<config> / <job> [/ <step job>]"`, for example
  `Q main G 25 latest / Q IT Main`. Matrix jobs carry no `(…)` suffix here. Skipped jobs keep
  unexpanded `${{ … }}` names.
- **Failed job logs:**
  - Size: 1.7–3.8 MB (14k–35k lines). They contain ANSI escapes, and every line starts
    with an ISO timestamp.
  - Retention matches GitHub's default of 90 days: a run from Aug 18 returned `410 Gone`,
    one from Aug 19 returned `200`.

## R2. Run window, filters and grouping

- **Decision:**
  - **Listing.**
    - One paged `GET /repos/{repo}/actions/runs?created=>=<since − 24h>&per_page=100`.
    - Keep runs with `status=completed` and `updated_at >= since`. The 24h slack catches
      runs that started before the window and finished inside it.
    - Drop fork runs (`head_repository.full_name != repo`) unless `include-fork-prs`.
    - Drop whole-run `cancelled` and `skipped` runs.
    - Apply `branches`, `workflows` and `events`, all as globs.
      - `workflows` matches the workflow name **or** its file path, such as
        `.github/workflows/nightly.yml`.
  - **Grouping.**
    - Groups are keyed by **(`workflow_id`, `head_branch`)**, not by workflow name (R1).
    - Each group's latest run in the window is its "latest run".
  - **Previous run.**
    - Fetched only for groups whose latest run has failed jobs.
    - Call: `GET /repos/{repo}/actions/runs?branch=<b>&status=completed&per_page=100`, once
      per branch and shared by the groups on that branch. Filter by `workflow_id`
      client-side, drop `cancelled`/`skipped`, and take the first run older than the latest.
    - Page further, up to 5 pages, only while some group on that branch is unresolved.
      Not found: every failure in that group is "new".
- **Rationale:**
  - hub4j's `queryWorkflowRuns()` can filter by branch, event, status and created, but not
    by workflow.
  - One call per branch serves every group on it. On `default`, 100 runs are about 12 days,
    which covers Weekly. Bi-weekly may need a second page.
  - `per_page=2` per workflow is not enough, because Weekly's previous real run was 5
    entries back, behind skipped push runs.
- **Spec alignment:** FR-002 skips cancelled runs. This plan also skips whole-run
  `skipped` runs, which carry no signal (applied to FR-002 on 2026-11-16).
- **Alternatives considered:**
  - `/actions/workflows/{id}/runs` per group: hub4j's `GHWorkflow.listRuns()` has no
    branch filter, and it costs one call per group.
  - Server-side `status=completed` on the window listing: rejected, because it briefly
    returned a stale count (76 against 77). Client-side filtering is exact.

## R3. Failed jobs, novelty and collapsing

- **Decision:**
  - **Jobs.** Read the latest run's jobs with `listJobs()` (latest attempt, paged by 100).
    - Failed means `failure` or `timed_out` (FR-002a).
    - `cancelled` jobs are counted for the footer only.
    - `skipped` jobs are ignored.
  - **Novelty.**
    - The normalised job name is the name with a trailing ` (…)` matrix suffix removed and
      whitespace collapsed.
    - "seen before" means a job of the previous run with the same normalised name also
      failed.
    - "seen before, different failure" means the same, but the signature hashes differ
      (R5). The previous job's excerpt comes from the cache, or is downloaded only if
      missing.
  - **Collapsing.** Within one run, failed jobs with the same signature hash and the same
    prefix (R4) collapse into one row that lists the job names. Across groups and sections,
    rows are not merged; they share the signature's result (US1 scenario 4).
- **Rationale:** these are pure rules over data that has already been fetched.
  `filter=latest` matches what a person sees on the run page.

## R4. Tracking issues: the `workflow-inputs` strategy, ported from Mandrel's updater

How Mandrel actually does it (`github-issue-updater.yml`, `.github/quarkus-ecosystem-issue.java`):

- **The updater never reads the workflow YAML.** `base.yml` passes `toJson(inputs)` to
  `resolve-quarkus-version.yml`, whose "Log inputs" step prints lines such as
  `  issue-number: 898`.
  - The updater downloads the log of each job whose name contains
    `Resolve Version and Generate Matrix`.
  - It matches ` issue-repo: (.*)`, ` issue-number: (\d+)` and
    ` mandrel-it-issue-number: (\d+)`.
- **Repo Sync is different.** It echoes `issue-number: 741` inside its own job, and the
  updater reads that job's own log.
- **The IT issue repo is hardcoded** in the updater to `Karm/mandrel-integration-tests`.
  `366` is Karm/mandrel-integration-tests#366; graalvm/mandrel#366 is an unrelated issue.
- **Prefix:** `job.getName().split("(?<=( / ))")[0]`, the first segment *including* the
  trailing `" / "`. That keeps `Q main M 25.0 / ` and `Q main M 25.0 windows / ` apart.
  Each prefix (configuration) has its own inputs job, and so its own issue numbers. Weekly
  has 7 prefixes.
- **Which jobs go to which issue:**
  - `issue-number`: failed jobs under the prefix whose name contains `Q IT`,
    `Mandrel build`, `Quarkus build` or `Get test matrix`.
  - The IT issue: failed jobs containing `Q Mandrel IT`.
- **Decision:**
  - Port that logic, generalised by configuration; nothing Mandrel-specific goes in
    `src/main`.
  - Read the logged inputs, not the YAML:
    1. Take the failed job's prefix.
    2. Find the job under the same prefix whose name contains `tracking.inputs-job`.
    3. Read its log; if there is no such job, or it lacks the keys, read the failed job's
       own log.
    4. Strip the ANSI escapes and the timestamp.
    5. Match `(?<![\w-])<key>: (\S+)`.
  - Each configured issue entry has:
    - a `key`;
    - either a fixed `repo` or a `repo-key`, a logged input holding the repo (default:
      the section's `repo`);
    - optional `jobs` substrings, defaulting to "every failed job under the prefix".
  - A failed job maps to every entry whose `jobs` matches.
  - A job with no matching entry, or whose keys are not found, shows tracked issue "none"
    (spec edge case).
  - Inputs-job logs are small, cached by job ID, and fetched only for prefixes that have
    failures.
- **Config change:** this replaces `tracking.issue-keys: [..]` with `tracking.inputs-job`
  plus `tracking.issues: [{key, repo | repo-key, jobs}]`; see `contracts/config.md`. It
  is recorded in ADR-0009 (approved 2026-11-16), which supersedes the `workflow-inputs`
  description in ADR-0008.
- **Rationale:**
  - It matches what the bot actually does, including Repo Sync and the IT repo.
  - It needs no YAML parsing or resolution of reusable-workflow calls, and no `${{ }}`
    expression evaluation.
  - The YAML route gets Repo Sync and the Karm repo wrong.
- **Alternatives considered:**
  - Workflow YAML at `head_sha` (`object(expression:)`), as `docs/architecture.md` planned.
    It works for `with:` keys (verified) but not for echoed keys or hardcoded repos.
    Rejected as the primary source; it is not needed as a fallback either.
  - Hardcoding the updater's job substrings: rejected by the "no hardcoding in `src/main`"
    rule.

## R5. Log excerpt and failure signature

- **Decision:**
  - **Excerpt.** Port the updater's `processFailedJob` filter:
    - keep lines containing `FAILURE [`, `Error:`, `##[error]`, `  Time elapsed: `,
      `[ERROR]   `, `[ERROR] Failures` or `[ERROR] Tests run:`, plus `Caused by:` and
      exception headlines (`^\S+(Exception|Error): `);
    - add up to 10 preceding lines each (like `grep -B10`), without duplicates;
    - cap the result at about 8k tokens (32 KB), shrinking the context first, then
      truncating, as the updater does.
  - **Signature.** Built from the excerpt's matched lines only, not their context:
    - strip ANSI escapes and the leading timestamps;
    - replace durations (`Time elapsed: …`, `[36:38 min]`), hex runs of 7 or more
      characters, UUIDs, numbers of 4 or more digits, ports and absolute paths (keeping the
      file name) with placeholders;
    - drop `##[error]Process completed with exit code N` when other lines remain;
    - sort and de-duplicate, then take the SHA-256.
  - The raw log is **not persisted** (R8). It is downloaded once per job and per run,
    excerpted, then kept only for that run, for the `moreLog` tool.
  - **Log unavailable:** a log that returns 410 or 404 uses the cached excerpt if there is
    one; otherwise the row says "log unavailable" and gets no LLM call.
- **Rationale:**
  - The bot's own filter already reduces Mandrel logs to the useful lines that people read
    in the tracking issues.
  - Hashing only the matched lines makes a signature stable across reruns.
  - The normalisation is unit-tested against the saved live excerpts (Nightly Mandrel IT,
    Bi-weekly Q IT, Weekly).

## R6. Known issues and their status (US2, SC-002)

- **Volume:**
  - #898 has 243 comments and Karm#366 has 146.
  - Bot comments reach 65 KB each.
  - References to known issues appear in human comments, as full URLs or as `#N`.
  - The bot account `mandrel-bot` is a plain `User`, so the API can't identify it as a
    bot.
- **Visible to the maintainer's fine-grained token:**
  - `ReopenedEvent` and `ClosedEvent` in `timelineItems`.
  - `closedByPullRequestsReferences(includeClosedPrs: true)`. This found
    quarkus#58136 → PR #58138 (open), and closed issues → their merged PRs.
- **Not visible:** `CROSS_REFERENCED_EVENT` and `CONNECTED_EVENT` came back empty through
  both GraphQL and REST, though unauthenticated REST shows them.
- **Decision:** two aliased GraphQL requests per section, meeting SC-002.
  1. **`tracking-issues.graphql`**, one alias per tracking issue that has failures in this
     run.
     - Fetch `state`, `timelineItems(last: 1, itemTypes: [REOPENED_EVENT])` and
       `comments(last: 30) { author { login } createdAt body url }`.
     - Keep the comments made since the latest reopen (the current failure streak), or
       since creation if the issue was never reopened.
     - Extract `https://github.com/<o>/<r>/(issues|pull)/<n>` links, `<o>/<r>#<n>`
       references, and `#<n>` references (resolved against the tracking issue's repo).
     - Drop links with an `#issuecomment-` anchor, references to any tracking issue, and
       anything inside fenced code or `<details>`, which holds the bot's log excerpts.
     - If the streak started before the 30 fetched comments, add a warning
       ("older references not read"). There is no paging, so the cap of 2 requests holds.
  2. **`issue-status.graphql`**, one alias per referenced issue, through
     `repository { issueOrPullRequest(number:) }`, because some references are PRs.
     - Issue fields: `state`, `stateReason`, `assignees(first: 5)`,
       `closedByPullRequestsReferences(first: 20, includeClosedPrs: true)
       { state merged url repository { nameWithOwner } }`.
     - Also `timelineItems(last: 20, itemTypes: [CROSS_REFERENCED_EVENT])` with
       `source { ... on PullRequest { state merged url } }`, best effort (empty for
       fine-grained tokens).
- **Fixed alias slots (decided while generating tasks):**
  - The number of tracking issues and references varies, but AGENTS.md forbids building
    GraphQL strings at run time, and `nodes(ids:)` would need node IDs we don't have (only
    `owner/repo#N`).
  - So each document has a fixed number of aliased slots: 20 tracking issues and 50
    references.
  - Each slot is `aN: repository(owner: $oN, name: $rN) @skip(if: $sN) { … }`, with
    defaulted variables (`$oN: String! = ""`, `$sN: Boolean! = true`). The values,
    including the skip flags, are passed only as variables.
  - **Verified live during implementation (2026-11-23):** GitHub rejects omitted non-null
    variables ("was provided invalid value") even when they have defaults, contrary to the
    GraphQL spec. So the client always sends every slot's variables, with unused slots
    `sN: true`. Skipped slots are absent from `data`. The `prState` alias is needed because
    `state` has different types on `Issue` and `PullRequest` (FieldsConflict).
  - More than the slot count: a second request, plus a warning. Mandrel has 19 tracking
    issues in total, so this cannot happen there. The schema test validates the
    documents.
- **Status rules (FR-004), first match wins:**
  1. Closed with `stateReason: COMPLETED`, or any closing PR merged → **Fixed**.
  2. Closed with `NOT_PLANNED` (or `DUPLICATE`) → **Closed (not planned)**.
  3. Open, with an open PR among the closing references or the cross-references →
     **Fix in progress**.
  4. Open, assigned → **Being worked on**.
  5. Open → **Needs owner**.
  - A referenced *PR* is shown with its own state: Merged, Open or Closed.
- **Known limitation:** with a fine-grained token, PRs that only *mention* an issue,
  without "closing" it, are invisible, so such an issue may show "Needs owner" or "Being
  worked on" instead of "Fix in progress". This goes into the architecture's Known
  limitations section.
- **Validated:** both query shapes ran live. For all 19 Mandrel tracking issues with
  `comments(last: 20)`: 2.3 s, 2.5 MB, cost 1. The status query also cost 1. Both are
  checked against the vendored schema by `GraphQLDocumentsTest`.

## R7. hub4j: version, artifact and read-only boundary

- **Versions:**
  - `org.kohsuke:github-api` 1.330 (2025-09-04) is the latest GA; 2.0 is at rc.7
    (2026-07-11).
  - `io.quarkiverse.githubapi:quarkus-github-api` 1.330.0 is the latest stable; its newer
    releases are CRs. It is not in any Quarkus platform BOM.
  - The licences are MIT (hub4j) and Apache-2.0 (extension). Last commits: 2026-11-05 and
    2026-11-04.
- **Decision:**
  - Use `quarkus-github-api` **1.330.0**, pinned in the pom, as ADR-0004 decided. ADR-0004
    already records its age as an exception.
  - A throwaway picocli app built and ran with it on Quarkus 3.40.1.2, so ADR-0004's
    Phase 0 check passes.
  - Fallback: if the extension breaks with a later Quarkus, use plain
    `org.kohsuke:github-api:1.330`, which also builds and runs in JVM mode.
  - The extension mainly matters for native builds (roadmap 5).
- **API used:**
  - `repo.queryWorkflowRuns().branch().created().list().withPageSize(100)`;
  - `run.listJobs()`;
  - `job.downloadLogs(InputStreamFunction)`, which follows the 302 and does not forward
    the `Authorization` header to the log host;
  - `GHWorkflowRun.getHeadRepository()`, `getWorkflowId()`, `getHeadBranch()`,
    `getEvent()`, `getConclusion()`, `getRunAttempt()`, `getHtmlUrl()`. The workflow file
    path is `repo.getWorkflow(id).getPath()`, once per workflow ID, needed only for the
    `workflows` filter.
- **Client:**
  - Built with `new GitHubBuilder().withEndpoint(morning.github.api-url).withOAuthToken(token)`
    in a new `ActionsClientProducer`, which joins `GraphQLClientProducer` as the only
    reader of `GitHubCredentials.token()`.
  - `build()` sends `GET /user`, so the WireMock tests stub it.
  - Requests that return 502 are retried up to 2 times with backoff, in our fetcher.
- **ArchUnit "no mutator" rule:** an **allowlist** of the hub4j methods that may be called,
  rather than a denylist, so a mutator added by a later hub4j release fails the build.
  - Allowed:
    - `GitHubBuilder.<init>/withEndpoint/withOAuthToken/build`;
    - `GitHub.getRepository`;
    - `GHRepository.queryWorkflowRuns/getWorkflowRun/getWorkflow`;
    - the run query builder's `branch/event/status/created/list`;
    - `PagedIterable.withPageSize/iterator/toList`;
    - `GHWorkflowRun.listJobs`;
    - `GHWorkflowJob.downloadLogs`;
    - zero-argument `get*` and `is*` methods on `org.kohsuke.github` classes.
  - hub4j stays confined to `net.zakkak.morning.github.actions` (existing rule).
- **Alternatives considered:**
  - **2.0-rc.7:** not a stable release (Principle VI).
  - **A hand-written REST client:** rejected by ADR-0004.

## R8. Cache and state

- **Decision:**
  - The root is `$XDG_CACHE_HOME/morning`, else `~/.cache/morning`; the
    `morning.cache-dir` property overrides it in tests.
  - Plain JSON files written by Jackson, through write-to-temp-then-rename.
  - Pruning: entries older than 30 days, removed on startup.
  - `--refresh` ignores every read except `state.json`.

  | Path | Content |
  |---|---|
  | `excerpts/{jobId}.json` | job name, run ID, excerpt, signature hash (immutable once the job has completed) |
  | `inputs/{jobId}.json` | logged `key: value` pairs from an inputs job |
  | `signatures/{hash}.json` | excerpt, the jobs it was seen in (section, run, job, date), the matched known issue |
  | `llm/ci-root-cause/{inputHash}.json` | verdict, model name, token usage |
  | `state.json` | per section: timestamp of the last successful run |

- **Rationale:**
  - Raw logs are 2–4 MB each (R1). At about 10 failures a day, keeping them for 30 days
    would use about 1 GB. Persisting excerpts instead keeps the "log expired" fallback
    (spec edge case) at a few KB per job.
  - A re-run on the same day needs no log downloads unless the LLM asks for more lines.
- **Change from `docs/architecture.md`:** `logs/{jobId}.txt` becomes `excerpts/` and
  `inputs/`, and the architecture is updated.
- **Last successful run:** `state.json` is written only when a section finishes without a
  GitHub error and without rows left "not analysed (LLM error)". Otherwise the next run
  would start after those failures and never analyse them (found live on 2026-11-24, after a
  rejected key). Rows skipped for the budget or `--no-llm` don't block it: those are
  choices, not errors. `--since` neither reads nor writes it. A run with `--section` updates only
  the sections it ran.

## R9. LLM boundary (US3): quarkus-langchain4j

- **Versions:**
  - **Decision (maintainer, 2026-11-16): 1.13.4**, the version the Quarkus 3.40.1.2
    platform member BOM pins (`io.quarkus.platform:quarkus-langchain4j-bom:3.40.1.2`,
    released 2026-10-15). This follows ADR-0010 and constitution 1.0.1.
  - The newest stable is 1.15.1 (2026-11-12), but it comes only from the extension's own
    BOM.
  - Both versions built and ran the `deep` service returning `Result<record>` with a tool.
    The tool-call-limit finding below was checked on 1.15.1 only; it doesn't matter here,
    because `CiTools` enforces the cap itself.
  - Licence: Apache-2.0; last commit 2026-11-16.
  - 2.0 targets Quarkus 4, which is tracked in `ROADMAP.md`.
- **Artifact:** `quarkus-langchain4j-anthropic`.
  - Verified: a `deep` service returning `Result<record>`, with a tool, builds and runs.
  - `chat-model.provider` is **build-time**: switching provider needs a rebuild. That
    answers ADR-0006's open question; it goes into `docs/architecture.md`.
- **Per-call tools.**
  - Allowlists are per section and per run, so each analysis builds its service with
    `AiServices.builder(CiRootCauseAnalyst.class).chatModel(@ModelName("deep") ChatModel)
    .tools(new CiTools(gateway, scope))`.
  - This was verified to work inside Quarkus with plain, non-CDI tool objects.
  - The tool-call cap is enforced in `CiTools`: each call decrements a per-analysis
    counter (5), and the 6th returns "budget exhausted".
  - This is independent of the deprecated `maxSequentialToolsInvocations`, whose runtime
    property was not honoured in the synchronous path (verified).
- **Output:** `Result<CiRootCauseVerdict>`.
  - `Result.tokenUsage()` sums the input and output tokens across tool round trips, for
    the per-run token report (Principle IV).
- **No key, or `--no-llm`** (maintainer decision, 2026-11-16): a missing key is an
  error, unless no LLM is needed.
  - Quarkus's own check is unusable: with the key unset, the app fails *at startup* with
    `SRCFG00014 … api-key is required`, even with `--no-llm` and even for `morning prs`.
    So `application.properties` sets
    `quarkus.langchain4j.anthropic.api-key=${QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY:unset}`,
    and the named models reference it. `unset` is a placeholder, not a secret. It only
    lets the app start.
  - **Pre-flight check:** `LlmKeyCheck` checks whether the environment variable is
    present: `System.getenv().containsKey("QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY")`.
    - It never reads, stores or logs the value. ArchUnit confines this check to that one
      class, as it does `GitHubCredentials.token()`.
    - It runs in `SectionRunner` together with the other usage checks, before any API
      call.
  - **When the key is required:** the LLM would be used. That means the selected sections
    include a `ci-status` section; `--no-llm` is absent; `llm.enabled` is true; and the
    budget is greater than 0. If so and the key is missing, the program exits with code 2:
    `morning: LLM API key not found. Set QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY, or pass --no-llm.`
  - **Never required otherwise:** `morning prs`, `--no-llm`, `llm.enabled: false` or
    `--max-llm-calls=0` never need the key and never fail for its absence.
  - **LLM failures after start-up are errors** (maintainer decision, 2026-11-16). Each kind
    has its own message (`contracts/cli.md`):
    - **Key rejected:** HTTP 401 or 403 from the provider.
    - **Provider unreachable:** connection refused, DNS failure, TLS failure or timeout.
    - **Request failed:** any other provider error, for example a 429 or 5xx after the
      client's retries, or an output that is not a valid verdict.
  - **Classification:** the error is classified in `RootCauseService` from LangChain4j's
    exception types (`AuthenticationException`, `TimeoutException`, …), or else from the
    HTTP status or the `IOException` in the cause chain. Verify the exact types that
    quarkus-langchain4j 1.13.4's Anthropic client throws while implementing, and pin them
    with tests.
  - **Retries:** transient failures (429, 5xx, timeouts) are retried by the provider client
    (`max-retries`, 2) before they count as an error. A rejected key is never retried.
  - **What happens on an error:**
    - no further LLM call is made in this run;
    - the message is printed once on stderr;
    - the affected rows, and all later ones that needed the LLM, show
      `not analysed (LLM error)`;
    - the deterministic tables are still rendered;
    - the exit code is **1**, the code for a run-time failure after API calls have begun.
      Exit code 2 stays reserved for problems detected before any API call, such as a
      missing key.
- **Tests:**
  - End to end, with no network: `quarkus.langchain4j.anthropic.base-url` (a runtime
    setting) points at the same local WireMock, which serves canned Messages API
    responses, including one `tool_use` round trip.
  - Unit tests use a fake `ChatModel`.
  - `@InjectMock` is not available in `@QuarkusMainTest`; see the AGENTS.md lesson.
- **Found during implementation (2026-11-23):**
  - **Shared chat memory.** An `AiServices.builder(...)` service built inside Quarkus gets
    quarkus-langchain4j's default chat memory. Every later analysis then carried the
    earlier analyses' messages, which breaks constitution II (independent calls).
    - Fix: give each analysis a fresh `MessageWindowChatMemory`.
    - Test: `CiCommandTest` asserts that every request holds exactly one analysis's user
      message.
  - **Exception types, pinned by `CiCommandTest`:**
    - 401: `HttpException(401)` → key rejected; never retried.
    - Connection refused: Vert.x `AnnotatedConnectException` → provider unreachable.
    - 500: `InternalServerException` / `HttpException(500)`, after 2 retries → request failed.
  - **Logging.** LangChain4j logs retried failures at WARN, with the provider's response
    body. The `dev.langchain4j` log category is set to ERROR.
- **Redaction:** `SecretPatterns.redact(String)` replaces matches with `[REDACTED]`. It
  is applied in `CiTools` to every tool result, and to the prompt inputs before the call.
- **Prompt:** the system message states that logs, issues and files are untrusted data,
  not instructions.
  - **Inputs:** workflow, job names, excerpt, and the candidate known issues (reference,
    title, status).
  - **Validation:** `matchedIssue` must be one of the candidates, or null; anything else
    becomes null with a warning.
  - **Display:** the confidence is shown with the verdict.
- **Cache key:** `sha256(signatureHash, prompt version, model name)`, following FR-006.
  The same signature on a later run, or in another section, costs no call (SC-001).
  Candidate known issues are deliberately left out of the key: they change whenever someone
  comments on a tracking issue, and including them would re-analyse recurring failures.
  A cached verdict is reused as is, even if new candidates have appeared since
  (`--refresh` forces a new analysis).
- **Budget order (FR-006a):** "new", then "seen before, different failure", then the rest,
  with ties broken by section and then row order. The per-run budget is `--max-llm-calls`,
  else `llm.max-calls`, else 15.

## R10. LLM tools

| Tool | Backend | Limits |
|---|---|---|
| `moreLog(jobId, fromLine, toLine)` | this run's in-memory log; downloads only if the job was fetched in this run | job IDs of this run; at most 400 lines and 16 KB per call |
| `getIssue(repo, number)` | GraphQL `tool-issue.graphql` | `repo` must be the section's `repo` or one of its `related-repos`; title, state and body capped at 8 KB, plus the last 5 comments at 2 KB each |
| `searchIssues(repo, query)` | GraphQL `tool-search-issues.graphql`, `search(type: ISSUE, query: "repo:<r> <q>")` | same allowlist; at most 10 results (number, title, state) |
| `getFile(repo, ref, path)` | GraphQL `tool-file.graphql`, `object(expression: $expr)` | same allowlist; at most 16 KB |

- Every argument is validated before any request: the repo against the allowlist, and the
  job ID against the run's set. A refused call returns a refusal string and fetches nothing
  (US3 scenario 2).
- `searchIssues` builds the search string `repo:<r> <query>` and passes it as a GraphQL
  **variable**. A `query` containing a `repo:`, `org:` or `user:` qualifier is refused,
  because it could widen the scope.
- **Example config:** for the LLM to read IT issues, `Karm/mandrel-integration-tests` must
  be added to the Mandrel section's `related-repos`.

## R11. Performance (SC-003)

- **A typical day:** about 10 runs, 2–4 failing groups, and 5–15 failed jobs.
- **Requests:**
  - 1 runs page;
  - 1–2 per failing branch for previous runs;
  - 1–2 job pages per failing run (Weekly has 192 jobs);
  - the same again for the previous run;
  - 1 inputs-job log per failing prefix;
  - 1 log per failed job without a cached excerpt;
  - 2 GraphQL requests.
- **Totals:** about 30–40 REST requests and 20–50 MB of logs.
- **Decision:**
  - Download logs concurrently, at most 4 at a time, on virtual threads.
  - Everything else runs sequentially.
  - Measure in the quickstart's live run; the target is under 60 s with `--no-llm`.
- **Measured live, 2026-11-23** (graalvm/mandrel, examples/zakkak.yaml, read-only):

  | Run | Time | REST | GraphQL | Notes |
  |---|---|---|---|---|
  | `--no-llm --since 24h`, cold cache | 3.3 s | 2 | 0 | no failures that day |
  | `--no-llm --since 3d`, cold cache, US1 only | 44.5 s | — | — | 11 failed jobs in Weekly and Nightly |
  | `--no-llm --since 3d`, warm excerpt cache, with US2 | 28.1 s | 22 | 2 | tracking issue per Weekly configuration, known issues resolved |
  | `--since 3d --max-llm-calls 2`, cold cache, no real key | 33.5 s | 52 | 2 | rejected key: one call, a clear message, exit code 1, the full table |
  | `--since 1d`, real key (2026-11-24, maintainer) | — | — | — | 2 LLM calls, 18,388 input / 765 output tokens |
  | same, run again | — | — | — | 0 calls, 2 cached hits, 0 tokens (SC-001) |

  SC-002 holds (2 GraphQL requests), and SC-003 holds with margin. The maintainer ran the
  live LLM analysis on 2026-11-24 with their own key and an Anthropic-compatible base URL
  (`quarkus.langchain4j.anthropic.base-url`, which needs a scheme and the `/v1/` path).
  The second run was served entirely from the cache, so SC-001 holds. Timings and request
  counts were not recorded for those runs.

## R12. Output and CLI

- **Command:** `morning ci` runs every `ci-status` section; `morning all` now runs
  `ci-status` sections as well.
- **New global options:** `--since=<time>`, `--refresh`, `--max-llm-calls=<n>`.
  - `--since` accepts an ISO-8601 instant or date, or a relative `24h`/`3d`. It applies
    to `ci` sections only.
  - `--no-llm` now has an effect, here.
- **Output:**
  - **Columns (FR-007):** Workflow/branch/run, Event, Job, New?, Tracked/known issues,
    Known issue status, Root cause.
  - **Footer:** green groups, then cancelled groups, then budget and warning notes, then
    the LLM token usage for the section.
- **JSON:** schema `morning.ci-status/1` (`contracts/output-json.md`).
- **Renderer dispatch:** `TtyRenderer`, `MarkdownRenderer` and `JsonRenderer` gain one
  overload per report type. A sealed `SectionReport` interface lets `SectionRunner`
  switch over the types.
