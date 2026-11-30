# Research: 001-my-prs

Phase 0 of `plan.md`. All findings were checked on 2026-11-13 against Maven Central, the
Quarkus 3.40.1 BOM, and GitHub's live GraphQL API (read-only queries).

## R1. Scope of this iteration: US1 and US3 now, US2 deferred

- **Decision:** implement US1 (PR status table) and US3 (configuration). Defer US2 (LLM
  relatedness) until feature 002's US3 has built the LLM boundary (gateway, toolbox,
  redaction, verdict cache), as `ROADMAP.md` already notes.
- **Rationale:** US2 is P3. Building the LLM boundary in two features at once would split
  that work. Without US2, the "failures related to me?" column shows only the rule
  results: "unrelated (fails on base)", "likely flaky", or "not analysed".
- **Consequence:** hub4j and the cache directory have no users in 001, so they arrive with
  002. The ArchUnit rules that confine hub4j are still added now, so the boundary exists
  before the first hub4j class does.
- **Alternatives:** building the whole skeleton (hub4j, cache, LLM) up front was rejected
  as YAGNI. Those parts would be untested until 002.

## R2. Configuration: Jackson YAML into records, not `@ConfigMapping`

- **Decision:**
  - Read the user's routine with `jackson-dataformat-yaml` (managed by the Quarkus BOM,
    2.21.7) into Java records.
  - Sections are polymorphic: `@JsonTypeInfo(use = NAME, property = "type")` with
    `@JsonSubTypes` (`my-prs`, `ci-status`, `review-candidates`, `summary`).
  - Unknown properties are rejected (`FAIL_ON_UNKNOWN_PROPERTIES`) to catch typos.
  - Constraints use Bean Validation (`quarkus-hibernate-validator`).
  - `application.properties` stays for app settings (LLM models and so on), not for the
    user's routine.
- **Rationale:**
  1. SmallRye `@ConfigMapping` has no type-discriminated polymorphism. A list of
     differently-typed sections would need one superset group with every field optional,
     plus hand-written per-type validation.
  2. Quarkus resolves config at startup, before Picocli parses `--config`, so a runtime
     `--config` path would need a pre-parsing `@QuarkusMain` and a custom config source.
  3. Jackson reports errors with a JSON path (for example `morning.sections[2].repo`),
     which satisfies "names the section and field" (spec 001, US3).
- **Alternatives:** `quarkus-config-yaml` with `@ConfigMapping`, as ADR-0008 proposed,
  was rejected for reasons 1 and 2. **ADR-0008 is updated on this branch.**
- **Note:** only the `my-prs` and `summary` section types are implemented here. Other
  types are accepted by the schema but rejected with "not supported yet (feature NNN)",
  so a full example config still parses.

## R3. My-PRs query shape and cost (validated live)

- **Decision:** one query, `my-prs.graphql`:
  - `search(query: "is:pr is:open author:@me archived:false", type: ISSUE, first: 50)`;
  - per PR: `number title url isDraft mergeable reviewDecision updatedAt
    repository{nameWithOwner owner{login}} baseRefName headRefOid`;
  - head commit `statusCheckRollup { state contexts(first: 100) { totalCount pageInfo nodes {
    ... on CheckRun {...} ... on StatusContext {...} } } }`.
  - Org filters are applied as `org:`/`-org:` qualifiers inside the search query. GitHub
    filters server-side, so no extra requests are needed. Checked live during
    implementation: several `org:` are ORed, `-org:` stack, and `org:` also matches
    personal accounts.
- **Evidence:** on the maintainer's account (17 open PRs) the query cost **2 points** and
  returned one page. The largest check list was 72 contexts, under 100.
- **Follow-up paging:** `pr-checks-page.graphql` (by PR node ID, `contexts(after:)`), only
  for PRs where `contexts.pageInfo.hasNextPage` is true.
- **`mergeable` is often `UNKNOWN`** (seen on 9 of 17 PRs), because GitHub computes it
  lazily. It is shown as "?", as the spec already says.

## R4. "Fails on base too": search recent base-branch history

- **Finding:** `baseRef.target.statusCheckRollup` (the base branch **head** commit) was
  non-null for **1 of 17** PRs. Many repositories (quarkusio/quarkus, oracle/graal) don't
  attach checks to every commit on their default branch.
- **Measured:** among the last 30 commits on the base branch, the number with a rollup was:

  | Repository | Commits with a rollup |
  |---|---|
  | quarkusio/quarkus `main` | 17 |
  | oracle/graal `master` | 6 |
  | graalvm/graalvm-community-jdk21u | 21 |
  | Karm/mandrel-integration-tests | 28 |

  Each query cost 1 point.
- **Decision:**
  - A second query, `base-and-attempts.graphql` (merged with R5's attempts lookup), runs
    only when at least one PR has a failing check. It has one alias per distinct (repo, base branch) and fetches
    `history(first: 30) { nodes { oid committedDate statusCheckRollup { contexts(first: 100) {...} } } }`.
  - For each failing check, find the **most recent** base commit whose rollup contains a
    check with the **same name**. If that check failed, mark the PR's failure
    *unrelated (fails on base)*.
  - If no base commit in the last 30 has that check, the result is "not analysed".
- **As built:** instead of one alias per (repo, base branch), the document is static and
  takes the base branches' Ref node IDs (from `baseRef { id }` in the search) as a
  variable: `bases: nodes(ids: $refIds)`. No query text is generated at runtime, which keeps
  Principle III simple. Paging runs *before* this query, because a failing check can be on
  a later page.
- **Rationale:** this widens the rule's coverage from about 6% of PRs to most of them, at
  a cost of one request.
- **Live result (2026-11-16):** 32 of the 33 failing checks on the maintainer's 6 failing
  PRs had no same-named check in the base history. The one that did
  (`/vm build,sulong JDK21` on graalvm-community-jdk21u) had passed on base, so it was
  correctly left as "not analysed". The rule never misfired, but it rarely fires.
- **Caveat:** check names sometimes differ between push and pull_request workflows. A
  missing name falls back to "not analysed", never to a wrong "unrelated".
- **Spec impact:** FR-003 and acceptance scenario 2 say "base branch's latest commit". The
  plan reads that as "most recent base commit carrying the same check". SC-001 (3
  requests or fewer) still holds: search, base history, and at most one paging request.
- **Update (2026-11-30): one request per base branch.** `BaseAndAttempts` failed on every live
  run for two days (HTTP 504 after the retries, sometimes a 200 with GitHub's "Unicorn!" page or
  a closed connection), while githubstatus.com reported no incident. Timed alone, read-only,
  for the maintainer's 6 failing PRs: `attempts` and `others` answered; `bases` for the 5
  branches got a 504. Per branch: graalvm/mandrel `default` 7.3 s (331 KB; every push adds
  skipped Nightly runs), oracle/graal `master` 3.1 s, quarkusio/quarkus `main` 2.0 s, the other
  two under 1 s. All 5 at depth 20 took 6.6 s, at depth 10 4.2 s.
  - **Decision:** `base-history.graphql` (`node(id: $refId)`, depth 30 kept), one request per
    distinct base branch; `attempts` and `others` stay together in `attempts-and-peers.graphql`.
    A failed branch request becomes a note and leaves that branch's checks to the other rules,
    instead of failing the section. SC-001 is amended to "+1 per distinct base branch".
  - **Alternative:** one request for all branches with a shallower history (15). It keeps the
    request count but sees fewer commits with checks (oracle/graal: 6 of 30 above) and still
    grows with the number of branches.
  - The retry now also covers a 200 that is not a GraphQL document and a closed connection.

## R5. "Likely flaky"

- **Decision:** part of `base-and-attempts.graphql`, only for PRs with failing CheckRuns,
  one alias per PR. It fetches the head commit's
  `checkSuites { nodes { checkRuns(filterBy: {checkType: ALL}, first: 100) { nodes { name conclusion } } } }`.
  A failing check is *likely flaky* if an earlier run with the same name on the same SHA
  succeeded.
- **Budget:** base history and attempts always travel in one request
  (`attempts: nodes(ids: $prIds)`, as built). Validated live: cost 4 points for 6 PRs and
  3 base branches. This keeps SC-001 at 3 requests or fewer.

## R11. "Fails on other PRs" and cancelled checks (added after the first live run)

- **Why:** in the live run, 32 of 33 failing checks had no base counterpart (R4). Yet one
  check, `/substratevm style,fullbuild JDKlatest`, failed on all four of the maintainer's
  oracle/graal PRs, which made unrelated changes and ran weeks apart. Three other "failures"
  were `CANCELLED` checks, most likely stopped by fail-fast after another job failed.
- **Decision (approved 2026-11-16):**
  - **A.** Compare a failing check with my other open PRs in the same repository and on the
    same base branch, with a different head commit. One other failure is enough, provided
    the check passes on no more of them than it fails on. Costs nothing: the data is
    already in the search response.
  - **C.** Only when A has nothing to compare with (I have no other open PR there): compare
    with the 30 most recently updated open PRs by anyone to that base. This needs at least
    2 failures, and failures ≥ passes. The data comes from an extra `others:
    nodes(ids: $repoIds)` block in `base-and-attempts.graphql`, with only those repos'
    IDs, so it adds **no request** (SC-001 unchanged). Live: cost 1 point and 117 KB for
    quarkusio/quarkus (30 PRs, 1,035 checks).
  - **B.** `CANCELLED` becomes its own outcome. It is shown, but it is not a failure, does
    not count as evidence, and does not trigger "fix CI".
  - **Order:** fails on base, then fails on other PRs, then likely flaky.
  - **Refinements (approved 2026-11-16, after reviewing the thresholds):**
    - *Recency window:* only peer results produced within **14 days** of my failing result
      count, for both A and C. Without it, a failure from before a since-fixed base
      breakage could clear a failure that really is mine. This is the one way the rule can
      hide my own failure. Times come from `CheckRun.completedAt` and
      `StatusContext.createdAt`, added to the existing fragments, so no extra request.
    - *No ties for C:* others' PRs need strictly more failures than passes (2–2 is not
      evidence). A keeps "failures ≥ passes", because the peers are my own PRs and I can
      judge them.
  - **Threshold check on live data:** among quarkusio/quarkus's 29 open PRs to `main`, 6
    checks failed anywhere, and each passed on more PRs than it failed on (for example
    `JVM Tests - JDK 21 Windows`, 2 failures and 14 passes). So C marks nothing there: the
    rule is conservative by design. Aggregate checks such as `CI Merge Gate` (7 failures,
    11 passes) can only be cleared when most PRs fail; their underlying jobs are still
    classified one by one.
- **Caveats:** stacked PRs that share commits but have different heads can both fail for
  the same real reason; the label says "likely". Matching check names with the version
  numbers stripped was rejected, because it would hide version-specific failures.
- **Live result (2026-11-16):** A marks the oracle/graal check on all four PRs, and three
  of them leave the CI-failure group. With the 14-day window it marks three of them:
  #14723's failure (2026-10-19) has no other result within 14 days, so it is "not
  analysed" again. #14954, #14893 and #14876 failed between 11-03 and 11-09. C ran for graalvm-community-jdk21u and
  Karm/mandrel-integration-tests but found no evidence: no other open PR had run those
  checks. Still 2 requests.

## R6. GraphQL client and safety wrapper

- **Decision:** `quarkus-smallrye-graphql-client` (BOM-managed). `DynamicGraphQLClient` is
  built programmatically with `DynamicGraphQLClientBuilder.newBuilder().url(...).header("Authorization", "Bearer " + token)`.
  The token never appears in config files.
- **`GraphQLQueries`:**
  - loads documents from `classpath:graphql/<name>.graphql` by name only (an enum of
    known queries);
  - rejects any document containing a `mutation` or `subscription` operation, using a
    comment-stripped keyword check;
  - passes values only as variables.
- **Schema check:** a test-scope `graphql-java` (BOM-managed, 25.0) parses every document,
  asserts each operation is a `query`, and validates it against a vendored
  `src/test/resources/github/schema.docs.graphql`, taken from GitHub's published public
  schema. The schema file is refreshed manually, with the date recorded in a sibling
  `SCHEMA_VERSION` file.
- **Base URL:** configurable (`morning.github.graphql-url`, default
  `https://api.github.com/graphql`) so tests can point it at WireMock.

## R7. Token resolution

- **Decision:** `GITHUB_TOKEN`, then `GH_TOKEN`, then `gh auth token`. The command runs
  with `ProcessBuilder` and a 10 s timeout, and its stdout is trimmed. Any failure gives
  "GitHub token not found" with the three options, and exit code 2. The token is held in a
  `GitHubCredentials` bean that has no `toString` exposure.
- **Secret-in-config check:** configuration string values are scanned with the same
  token patterns as the future redaction filter (`gh[pousr]_…`, `github_pat_…`,
  `sk-ant-…`). A match is a config error that names the field and never prints the value.

## R8. Testing stack

| Tool | Version | Use |
|---|---|---|
| `quarkus-junit` (renamed from `quarkus-junit5`) | BOM | `@QuarkusTest`, `@QuarkusMainTest` for CLI end-to-end tests |
| `org.wiremock:wiremock-standalone` | **3.13.2** (latest stable; 4.0 is in beta, project active 2026-11-13) | Local stand-in for GitHub; GraphQL stubs matched on `operationName` |
| `com.tngtech.archunit:archunit-junit5` | **1.5.1** (2026-09-25) | Read-only boundary rules |
| `graphql-java` | BOM 25.0, test scope | Schema validation of `.graphql` documents |

**As built:**

- `quarkus-wiremock-test` was dropped. `@QuarkusMainTest` does not inject its
  `@ConnectWireMock` client, so `PrsCommandTest` starts WireMock itself and passes the URL
  as a system property.
- Fixtures are **hand-written in the recorded shape** rather than sanitised recordings.
  The shape was captured from the live API, but real data doesn't cover every scenario
  (for example, no live failure fails on base). They live under
  `src/test/resources/fixtures/my-prs/`, with a scenario table in its README.

## R9. Terminal width and links

- **Width:** `--width`, then `$COLUMNS`, then `stty size` on `/dev/tty` (500 ms timeout),
  then 120. No JLine dependency.
- **TTY detection:** `System.console() != null && System.console().isTerminal()` (Java 22+).
  OSC-8 links are used only on a TTY.
- **Width calculation:** ignore OSC-8 escape sequences. Cell text is treated as
  single-width code points, which is good enough for PR titles; wide characters are a
  known limitation.

## R10. Project coordinates

- `groupId` `net.zakkak`, `artifactId` `morning`, base package `net.zakkak.morning`.
- Fast-jar packaging. A Maven wrapper is generated with `mvn wrapper:wrapper`, so
  `./mvnw` works without a system Maven.

---

# US2: LLM relatedness verdict (research of 2026-11-26)

US1 and US3 shipped without US2 (R1). 002 built the LLM boundary; 003 and 004 added the
lessons on small models, thinking and budgets. These findings plan only the US2 delta.

## R12. Live count: how many calls `prs` needs

Live `prs --no-llm` on 2026-11-26 (15 open PRs): 17 failing checks, 3 classified by the
rules, **14 unclassified**, all GitHub Actions jobs. Their logs, run through `LogExcerpter`
and `SignatureNormaliser` unchanged:

| PR | Unclassified checks | Distinct signatures | Note |
|---|---|---|---|
| Karm/mandrel-integration-tests#456 | 10 | 7 | 4 jobs share one signature; excerpts 5–18 KB |
| quarkusio/quarkus#58770 | 2 | 2 | one excerpt hits the 32 KB cap (134 markers) |
| oracle/graal#14723 | 1 | 1 | |
| graalvm/graalvm-community-jdk21u#313 | 1 | — | log expired (HTTP 410) |

- **Decision:** one call per (PR, signature), as clarified: **10 calls** on this day, instead of
  13 calls with one per check. Raise the default `llm.max-calls` from 15 to **30**.
- **Rationale:** with `morning all`, `prs` alone would take 10 of 15, leaving 5 for CI root
  causes, hints (`--explain`, up to 5) and the summary (1). 30 covers that day: 10 + CI + 5 + 1.
  Later runs are mostly cached (R16), so the budget is a first-run cap, not a daily cost.
- **Alternatives:** keep 15 and let the CI step get what's left (it would often get nothing);
  a per-section budget (more config, and nobody has asked for one yet).

## R13. Excerpts and signatures for my PRs' checks

- **Decision:** for an Actions check run, `databaseId` is the job ID (the check URLs end in
  `/job/<databaseId>`). Add `databaseId` to `CheckFields`. hub4j `GHRepository.getWorkflowJob(id)`
  registers the job in `ActionsFetcher` (new `job(repo, id)`), then the existing `log(id)`
  downloads it. Excerpt and signature reuse 002's code and 002's cache (`excerpts/{jobId}.json`):
  `FailureAnalyser.signatures(…)` moves into a shared `ci.JobExcerpts`, used by both.
- Costs: 2 REST requests per uncached job, on the first run only, and only when the LLM is in
  use. `--no-llm` downloads nothing, so SC-001 (≤ 3 GraphQL requests) is unchanged.
- Expired logs (410/404) are already reported by `ActionsFetcher.log`, not thrown: the check
  shows "not analysed (no log)".
- **Alternatives:** GraphQL `CheckRun.annotations` (often only "Process completed with exit
  code 1"); listing the run's jobs first (one extra request and the run must be listed).

## R14. Checks from other CI systems

- **Decision:** a check run from another app gives the LLM its GraphQL `title`, `summary` and
  `text` (8 KB cap); a commit status gives its `description`. The signature is the hash of the
  normalised text (`SignatureNormaliser` over its lines). Empty text: "not analysed (no log)".
- **Rationale:** the spec's edge case ("only its summary text is available"). None of the live
  checks needed it (R12), so it stays minimal.

## R15. Changed files and the diff tool

- **Decision:** one new query, `pr-relatedness.graphql`, only when something will be analysed:
  `nodes(ids: $prIds)` → `changedFiles`, `files(first: 100) { path additions deletions }`;
  `nodes(ids: $checkIds)` → `title summary text` for non-Actions check runs (R14). One request
  for all PRs (a handful; `files` costs 1–4 s per 100 PRs, 003 R1).
- The one-file diff (spec: "it may pull one file's diff") is a tool, `PrTools.getPrDiff(path)`:
  hub4j `getPullRequest(n).listFiles()` → `getPatch()` (GraphQL has no patches; AGENTS.md).
  `path` must be one of the PR's listed files. At most **1 tool call per analysis**, and the
  run-wide tool budget as in 002. Capped at 16 KB and redacted by the gateway.
- New hub4j allowlist entries: `GHRepository.getWorkflowJob`, `GHRepository.getPullRequest`,
  `GHPullRequest.listFiles`, `GHPullRequestFileDetail.getFilename`, `…getPatch`.
- **Alternatives:** the root-cause tools (`moreLog`, `getIssue`, `searchIssues`, `getFile`):
  not needed by the spec, and each adds tokens and requests.

## R16. Model, output shape and cache key

- **Model:** `fast` (Haiku 5.5, `thinking.type=disabled`, `max-tokens` 1024), as already
  planned in `docs/architecture.md`. One short judgement over a file list and an excerpt; about
  4–9k input tokens. Switch to `deep` only if live verdicts are poor (one property change).
- **Output:** `PrRelatednessVerdict { related, confidence, reason }`, all strings, normalised in
  code (003 R11): `related` → `RELATED`, `NOT_RELATED`, `UNSURE` (anything else is `UNSURE`);
  `confidence` → `LOW`, `MEDIUM`, `HIGH` (anything else is `LOW`); `reason` at most 2 sentences.
  The prompt gives an example of the "unsure" answer.
- **Errors:** an unreadable answer (`OutputParsingException`) is that signature's problem:
  "not analysed (unreadable answer)", and the run goes on. Any other failure is classified by
  `LlmErrors`, reported once, and stops further calls (as in 002).
- **Cache key:** SHA-256 of prompt version, model, repo, PR number, head SHA and signature hash
  (`llm/pr-relatedness/{key}.json`). This refines FR-006's "(head SHA, check name)": checks
  sharing a signature share one verdict, and a re-run on the same commit that fails
  differently gets a new signature, so it is not judged by a stale verdict. FR-006 is updated.

## R17. Budget order in a run

- **Decision:** relatedness verdicts first, then CI root causes, then review hints, then the
  summary. Within `prs`, signatures in the rule order of the PRs (FR-004 before verdicts), then
  check order.
- **Rationale:** my own PRs come first in the summary's default order (`changes-requested`,
  `my-ci-failures`, …). The verdicts must exist before `prs` prints, and `prs` already runs
  inside the section loop, before the CI step: the simplest wiring is to resolve them there and
  give the later steps `budget − used`, as 003 and 004 do.

## R18. The key is now needed for `prs`

- **Decision:** `LlmKeyCheck.needed` adds `MyPrsSection`. `morning prs` without a key now exits
  2 with "LLM API key not found… or pass --no-llm", like `ci`.
- **Alternatives:** require the key only when there are unclassified failures (contradicts
  "checked before any API call", FR-006b of 002); silently skip without a key (hides a
  misconfiguration).

## R19. What counts as unrelated after a verdict

- **Decision:** one rule, `CheckFailure.unrelated()`: the class is unrelated, or the verdict is
  `NOT_RELATED` with `HIGH` confidence. `PrSorter` (group and `fix CI` action) and
  `SummaryBuilder` (`my-ci-failures`, reading the saved JSON's `verdict`) both use it. After
  verdicts, PRs are sorted again.

## R20. `CheckRun.databaseId` is 64-bit in practice (found while implementing, 2026-11-26)

The vendored schema types `CheckRun.databaseId` as `Int` (32-bit), but job IDs are now about
1.4 × 10¹¹. A live query (Karm/mandrel-integration-tests#456) returned `139894577206`, equal to
the job ID in `detailsUrl`. `PrJson` reads it with `asLong()`; the schema test still passes
because it checks the document, not the value range.

## R21. Found by the end-to-end tests (2026-11-26)

- **Repository lookups.** hub4j reads `/repos/{owner}/{name}` before `getWorkflowJob`: 1 more
  REST request per repository, once per run. An unreadable repository is now a section error,
  not "no log" (`ActionsFetcher.job`).
- **A race in `ActionsFetcher.repo()`.** `JobExcerpts` downloads logs on parallel threads, and
  the relatedness path looks the job up inside the download, so several threads filled the
  repository `HashMap` at once (4 lookups instead of 1 in the fixture). `repo()` is now
  synchronized. 002 was not affected: it lists jobs serially before downloading.
- **Expired logs are looked up again on every run** (repository, job, log: 3 requests), because
  only successful excerpts are cached. Left as is: expired logs are rare in open PRs (1 of 14 live),
  and caching a negative result would hide a re-run.

## R22. Live LLM run (T071, 2026-11-26)

Maintainer's key, `examples/zakkak.yaml`, `morning prs`, twice:

| Run | Calls | Cached | Input / output tokens |
|---|---|---|---|
| 1 | 6 | 0 | 26,007 / 915 (about 4.3k input per call, inside R16's 4–9k) |
| 2 | 0 | 6 | 0 / 0 |

- **Count.** That day had fewer failures than R12's: 8 unclassified checks (Karm/mandrel-integration-tests#456
  4 → 3 signatures, quarkusio/quarkus#58795 2, oracle/graal#14723 1, graalvm-community-jdk21u#313 1
  with an expired log). 6 signatures, so 6 calls. oracle/graal#14876 and #14893 stayed with the rule
  "fails on other PRs" and made no call.
- **Verdicts.** 1 not related (high; an apt mirror failure, so #58795's PQC Tests leaves
  "fix CI"), 1 not related (medium; a gate `ABORT` on #14723, still counted as possibly mine) and
  4 unsure (low). The unsure ones are honest: an aggregate "CI Merge Gate" excerpt with no detail, and
  #456's unwhitelisted OpenTelemetry warnings, which the PR's Quarkus 4 patches could cause.
- **The diff tool was not used.** The token count fits single-turn calls, and two reasons say the
  diff was not read, although #456's excerpt points at files the PR changes, the case the prompt
  allows. The cache doesn't record tool calls, so this is an inference. Left as is: the verdicts
  are cautious rather than wrong. If later runs stay mostly "unsure", try the prompt
  (call `getPrDiff` when the excerpt names a changed file) or `deep` (R16).
- **Wording.** One reason talks about the model itself ("so I did not read a diff"). Harmless; not
  worth a prompt change on its own.
- The Merge column showed `?` on the first run and real values on the second: GitHub computes
  `mergeable` lazily (US1 behaviour, unrelated to US2).
