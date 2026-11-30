# AGENTS.md

Operational guidance for coding agents working on `morning`. **The binding rules are in
[`.specify/memory/constitution.md`](.specify/memory/constitution.md).** Read it first.
If anything here conflicts with it, the constitution wins.

## What this is

A Java/Quarkus CLI that runs a configurable daily developer routine on GitHub. The
routine is YAML-defined sections (`my-prs`, `ci-status`, `review-candidates`, `summary`;
ADR-0008). It is deterministic first, and calls an LLM only in isolated, credential-free
calls. The maintainer's routine, in `examples/zakkak.yaml`, is the reference for tests.

## Where things are

| Path | What |
|---|---|
| `.specify/memory/constitution.md` | Binding principles (read-only boundary, LLM isolation, and so on) |
| `ROADMAP.md` | Ordered features and their status |
| `specs/NNN-feature/` | Spec Kit artifacts: `spec.md`, `plan.md`, `research.md`, `tasks.md`, … |
| `docs/architecture.md` | Current and target design: components, GitHub access table, LLM boundary, CI pipeline |
| `docs/adr/` | Decisions and their reasons. Append-only now that 001 is merged: supersede, don't rewrite |
| `examples/` | Example configurations; `zakkak.yaml` is the reference config |
| `.specify/templates/`, `.agents/skills/speckit-*` | Spec Kit templates and agent-agnostic skills (managed by `specify`, Codex integration; don't hand-edit) |

## Agent setup

Project skills live in `.agents/skills/` (ADR-0007).

- **Codex, opencode, omp, pi and other agents** read `.agents/skills` and `AGENTS.md`
  natively. Invoke skills as `$speckit-plan` (Codex) or your agent's equivalent.
- **Claude Code** reads the same skills through the symlink
  `.claude/skills -> ../.agents/skills`. Invoke them as `/speckit-plan`. Claude Code
  reads `AGENTS.md` natively, because the repo has no `CLAUDE.md`. Don't add one.
- Skill text uses Codex's `$speckit-…` syntax. Read it as your agent's own invocation
  syntax.

## Workflow (Spec Kit)

Skill names below are agent-neutral. Invoke them with your agent's syntax (see above).


1. Pick the next item from `ROADMAP.md`.
2. Specify: `speckit-specify` for new features. 001–004 are already specified.
3. Run `speckit-clarify` while any `[NEEDS CLARIFICATION]` markers remain.
4. **Gate:** the maintainer approves the spec.
5. Plan: `speckit-plan`. When planning, **also read `docs/architecture.md` and the
   relevant ADRs**. The plan template only loads the spec and the constitution. Also
   read the previous feature's `research.md` for live API findings, and skim the code:
   the shared packages (`cli`, `config`, `github`, `render`) already exist.
   - Select the feature first. The git extension isn't installed, and
     `.specify/feature.json` is git-ignored per checkout, so in a fresh clone run the
     scripts with `SPECIFY_FEATURE_DIRECTORY=specs/NNN-name` (it is then persisted to
     `feature.json`). Otherwise they fail with "Failed to resolve feature paths".
6. **Gate:** the maintainer approves the plan.
7. `speckit-tasks`, then `speckit-analyze`.
8. Implement: `speckit-implement`, on the branch named after the spec directory (for
   example `001-my-prs`). Commit locally per task.
9. Close out:
   - update `docs/architecture.md` (the "Implemented" column);
   - update the `ROADMAP.md` status;
   - add an ADR for any cross-cutting decision;
   - add new lessons below.
10. **Gate:** the maintainer reviews before merge.

## Commands

```bash
./mvnw verify                        # build + all tests (no network)
./mvnw package -DskipTests           # just the jar
java -jar target/quarkus-app/quarkus-run.jar --config examples/zakkak.yaml prs
./mvnw quarkus:dev -Dquarkus.args="prs --no-llm"
./mvnw package -Dnative -DskipTests  # native executable (add -Dquarkus.native.container-build=true without a local Mandrel)
./mvnw verify -Dnative               # also runs every *IT against the native executable (offline)
```

Opt-in live tests (`-Dmorning.live=true`) are reserved by the constitution; none exist yet.
For live checks, run the jar (read-only) as in `specs/001-my-prs/quickstart.md`.

## Conventions

- Java 25. Use records for all data passing between fetch, analyse and render.
- GitHub data uses GraphQL by default: one named `.graphql` file per query in
  `src/main/resources/graphql/`, executed through `GraphQLQueries`. Use hub4j **only** for
  Actions runs, jobs and logs, and PR diffs (ADR-0004).
- Never build GraphQL query strings at runtime. Pass values as variables.
- LLM calls go through `@RegisterAiService(modelName = "fast"|"deep")` interfaces with
  record outputs. No provider-specific code (ADR-0006).
- Every new GitHub interaction gets a WireMock fixture. Tests must not use the network.
- No repository, label, path or person is hardcoded in `src/main`. Everything
  user-specific comes from configuration. Defaults may exist only for generic settings
  (for example score weights).

## Hard don'ts

These summarise the constitution:

- Don't add any code path that writes to GitHub or other services.
- Don't pass tokens or keys to anything except their one client. Never log them.
- Don't disable TLS verification.
- Don't push, open PRs or issues, or comment anywhere unless the maintainer explicitly
  asks. Local commits are fine.
- Commits: end with `Assisted-By: <Tool> <Model>`.

## Lessons learned

<!-- Append short, durable lessons here (gotchas, surprising behaviour), one bullet each. -->

- GitHub GraphQL has no Actions job logs, no workflow listing or run filters, and no PR
  patches. Don't try to use it for those.
- hub4j has no Issue Timeline API and no combined-status call, and some of its getters
  trigger lazy extra requests.
- `specify integration switch` (specify-cli 1.4.0) drops the execute bit from
  `.specify/scripts/bash/*.sh`, even though it reports setting it. Restore it with
  `chmod +x`.
- `@QuarkusMainTest` does not inject test resources (for example `@ConnectWireMock`),
  and a `QuarkusTestResourceLifecycleManager`'s statics live in a different class loader
  from the test's. Start WireMock in the test and pass its URL as a system property,
  which every launch reads (see `PrsCommandTest`).
- The generated pom skips `*IT` classes (`skipITs=true`, failsafe). Name `@QuarkusMainTest`
  classes `*Test` so `./mvnw verify` runs them. The JUnit artifact is `quarkus-junit`.
- Surefire sets `GITHUB_TOKEN` to a sentinel, so tests can never use a real token and
  SC-003 tests can look for it in all output.
- Base branches often don't run the same checks as PRs. oracle/graal `master` only shows
  skipped jobs with unexpanded names (`/${{ matrix.env.PRIMARY }} …`), and a PR that
  changes a matrix gets new, version-bearing check names. In a live run on 2026-11-16, 32
  of 33 failing checks had no base counterpart; the one that did had passed on base. So
  "fails on base" rarely fires; "fails on other PRs" (research R11) catches more.
- Several `org:` qualifiers in one GitHub search are ORed, `-org:` qualifiers stack, and
  `org:` also matches personal accounts.
- **graalvm/mandrel tracking issues.** The issue updater reads tracking-issue numbers from
  *logged* workflow inputs, not from the workflow YAML. `mandrel-it-issue-number` issues live
  in `Karm/mandrel-integration-tests`. The default branch is named `default`. Every push
  creates whole-run `skipped` Nightly, Weekly and Bi-weekly runs. Workflow names are not
  unique; group by `workflow_id`.
- **Cross-references and fine-grained tokens.** GitHub hides `CROSS_REFERENCED_EVENT` and
  `CONNECTED_EVENT` from the maintainer's fine-grained token, through GraphQL and REST alike.
  `closedByPullRequestsReferences(includeClosedPrs: true)` is visible. `ReopenedEvent` is
  visible too.
- **Omitted GraphQL variables.** GitHub rejects omitted non-null variables even when they
  have defaults. With the fixed-slot `@skip` documents, send every slot's variables.
  `state` must be aliased (`prState`) where `Issue` and `PullRequest` share a selection.
- **Shared chat memory.** `AiServices.builder(...)` inside Quarkus picks up
  quarkus-langchain4j's default chat memory, which is shared across calls. Give every
  independent call a fresh `MessageWindowChatMemory`. `CiCommandTest` checks this.
- **Startup without an LLM key.** Without an API key the app fails at startup, even for
  `--no-llm`. Keep the `unset` placeholder in `application.properties`. `LlmKeyCheck`
  checks the variable's presence when the LLM is needed.
- **LLM tests.** In `@QuarkusMainTest`, stub the LLM with WireMock: set
  `quarkus.langchain4j.anthropic.base-url` as a system property. `@InjectMock` is not
  available there.
- **Noisy loggers.** hub4j logs a WARN for every unknown enum value (for example the event
  `dynamic`). LangChain4j logs retried failures at WARN with the provider's response body.
  Both categories are raised to ERROR.
- **WireMock fixtures with absolute URLs.** Use the placeholder `{{request.baseUrl}}` and
  replace it in the test (`CiFixtures`), not with Handlebars templating: fixtures contain
  `${{ … }}`.
- **Anthropic credentials.** quarkus-langchain4j-anthropic sends only `x-api-key`. OAuth tokens
  (`sk-ant-oat…`) need `Authorization: Bearer`, so they always get a 401. Use an API key.
- **Anthropic base URL.** `quarkus.langchain4j.anthropic.base-url` needs the scheme and the
  `/v1` path (`https://host/v1`); a trailing slash is optional. Without a scheme the client fails
  before sending anything; without `/v1` it posts to `/messages`. Either way `morning` reports
  "LLM request failed" (checked 2026-11-26 against a local server).
- **Stubbed LLM tests prove the plumbing, not the provider.** WireMock accepts any request
  shape. Before a live check, print a recorded request body from `CiCommandTest` to see exactly
  what goes out (2026-11-24: `model`, `max_tokens`, `stream`; no sampling parameters).
- **Partial success and saved state.** Anything that advances a saved window must ask whether
  every row was actually processed. A run with LLM errors used to move `state.json` past the
  failures it never analysed (fixed; research R8).
- **GraphQL page timeouts.** GitHub answers HTTP 502 when a GraphQL request takes more than about
  10 s. `files`, the head commit's `statusCheckRollup` and `reviewDecision` are the expensive
  fields (1–4 s each per 100 PRs). Scan light, then fetch details with `nodes(ids:)` for the few
  rows that need them (003 research R1). `GraphQLQueries` retries 502/503/504, a 200 that is not
  GraphQL (GitHub's "Unicorn!" page) and a closed connection twice. Base-branch history is one
  request per branch: one branch alone took 7.3 s (001 research R4, update of 2026-11-30).
- **Open-PR scans.** `search` with `is:pr is:open -is:draft -author:@me` beats
  `repository.pullRequests(states: OPEN)`: drafts and my own PRs are dropped on the server. Search
  returns at most 1,000 results.
- **Two kinds of globs.** `ci.Globs` (job, branch and workflow names) lets `*` cross `/`.
  `reviews.PathGlob` (file paths) is git-style: `**/` matches zero or more directories, and `*`
  stays within one segment. Don't swap them.
- **Nulls in config maps.** `Map.copyOf` and `List.copyOf` throw on null values, so `weights: {age: ~}`
  crashed in the record constructor before validation. Copy maps that validation must see with
  `new LinkedHashMap<>(…)`.
- **Thinking eats `max_tokens`.** Current Claude models think by default (Haiku 5.5 and Sonnet 5.5
  included). A low `max-tokens` for a "short" answer can be spent entirely on thinking: the
  response has `stop_reason: max_tokens` and no text block, which LangChain4j reports as
  `OutputParsingException`. For simple extractions set `chat-model.thinking.type=disabled` (where
  the model allows it) and leave headroom. To see one raw response, run a single call with
  `-Dquarkus.langchain4j.anthropic.<model>.log-responses=true` and the
  `io.quarkiverse.langchain4j.anthropic` category at INFO; never turn on `log-requests` (headers
  carry the key) (003 research R12).
- **Structured output from small models.** An enum field in an AI-service record makes the whole
  answer unreadable (`OutputParsingException`) when the model writes `"medium"`, `""` or `"N/A"`.
  For the `fast` model, use strings and normalise them in code, give an explicit example of the
  "nothing to say" answer, and treat a parse failure as that row's problem, not a provider error
  (003 research R11).
- **Measuring a Claude Code skill run.** Each assistant message in `~/.claude/projects/<project>/*.jsonl`
  carries `usage` (input, cache read, cache creation, output). Sum the messages from the slash
  command to the next user prompt, plus `subagents/*.jsonl` started in that window, counting each
  message ID once. That gave the original skill's 1.74M-token baseline (004 research R1).
- **`CheckRun.databaseId` is 64-bit.** The schema says `Int`, but GitHub sends job IDs around
  1.4 × 10¹¹ (equal to the `/job/<id>` in `detailsUrl`). Read it with `asLong()` (001 research R20).
- **hub4j and threads.** `GitHub.getRepository` costs a request, and `ActionsFetcher` caches
  repositories, so its lookup must be synchronized once anything calls it from `JobExcerpts`'
  parallel downloads (001 research R21). A plain `HashMap` there fetched one repository 4 times.
- **`prs` needs the LLM key** since 001 US2. US1 launch tests pass `--no-llm`; US2 tests live in
  `PrsVerdictsTest`, with the LLM stubbed as in `CiCommandTest`.
- **Saved results are contracts.** The summary reads each section's `--format json` document from
  `results/`, so a renderer change is a summary change. Keep the schemas additive, and every
  launch test needs its own `morning.cache-dir`, now that every command writes there.
- **Native registration (ADR-0011).** Jackson needs reflection for every record it touches, and a
  native image keeps it only for registered classes. A type reachable from one of the 11 roots
  needs nothing; a new root (a cache file outside `Entries`, a new LLM input or section type) needs
  `@RegisterForReflection(registerFullHierarchy = true)`, and a new run-time resource directory
  needs `quarkus.native.resources.includes`. Only `./mvnw verify -Dnative` catches a miss: run it
  before merging such a change. The walk does not go from an interface to its implementations.
- **Native launch tests.** `@QuarkusMainIntegrationTest` forwards only `quarkus.*` system
  properties to the launched binary, plus what test resources return; `ForwardTestProperties`
  returns the tests' `morning.*` ones. The binary inherits failsafe's environment (so failsafe
  needs the same sentinels as surefire) and runs with the `prod` profile unless
  `quarkus.test.integration-test-profile=test` is set. Every new `@QuarkusMainTest` class gets an
  empty `*IT` subclass.
- **Native trust store.** The executable carries the CA certificates of the JDK that built it.
  Behind a TLS-intercepting proxy, pass `-Djavax.net.ssl.trustStore=<system Java CA store>` at run
  time. hub4j then reports HTTP code -1; `ActionsFetcher` shows the cause instead.
- **Display width.** Table widths are terminal columns, not code points: `DisplayWidth` walks
  grapheme clusters (`\X`) and uses `Character.isEmojiPresentation` plus the East Asian Wide
  ranges; no library needed (006 research R5). `⚠` (U+26A0) is one column by those rules but many
  terminals draw it wide, so it is not used as a symbol.
- **Colour is a `tty`-only concern.** Views give values a `Tone`; only `Table` and `TtyRenderer`
  emit SGR codes, after wrapping (like OSC-8 links), and only when `TerminalInfo.colour()` holds.
  `md`, `json` and `results/` never see tones. A new status value needs a tone in its view and a row
  in `specs/006-coloured-output/contracts/tty-output.md`; launch tests never run in a terminal, so
  `ToneMappingTest` is where tones are checked.
