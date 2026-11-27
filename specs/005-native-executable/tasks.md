# Tasks: Native executable built with Mandrel

**Input**: `specs/005-native-executable/` (plan approved 2026-11-27)

**Prerequisites**: plan.md, spec.md, research.md, data-model.md, contracts/build.md, quickstart.md

**Tests**: requested by the spec (US2 is a test; R5 and the HTTP -1 fix get tests).

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel (different files, no dependency on an unfinished task)
- Tasks marked `[X]` were done in the spike (10d963b, 48aef2c) or the plan's prototype (fde6200).

## Phase 1: Setup

- [X] T001 Add `quarkus.native.resources.includes=graphql/**,prompts/**` to `src/main/resources/application.properties` (R3)
- [X] T002 Set failsafe's environment in `pom.xml`: `GITHUB_TOKEN=morning-test-sentinel-token`, empty `GH_TOKEN`, `MORNING_TEST_LLM_KEY` sentinel, and exclude `QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY` (R4)
- [X] T003 Add `quarkus.test.integration-test-profile=test`, with its comment, to `src/main/resources/application.properties` (R4)

## Phase 2: Foundational (registration roots)

- [X] T004 Annotate the 11 roots in data-model.md with `@RegisterForReflection(registerFullHierarchy = true)`: `config/{ConfigFile,MyPrsSection,CiStatusSection,ReviewCandidatesSection,SummarySection}.java`, `cache/{Entries,SavedResult}.java`, `llm/{CiRootCauseInput,ReviewHintInput,SummaryInput,PrRelatednessInput}.java` under `src/main/java/net/zakkak/morning/` (R2)
- [ ] T005 [P] Say in the Javadoc of each of the 11 root types why the annotation is there, in one sentence: it is where JSON reading or writing starts, everything reachable is registered with it, and a new root needs the same annotation (see ADR-0011). Files as in T004.

**Checkpoint**: `./mvnw verify` passes (352 tests, no Mandrel).

## Phase 3: User Story 1 - Build and run a native `morning` (P1) 🎯 MVP

**Goal**: one documented build command; the executable behaves like the JVM build.

**Independent Test**: `./mvnw package -Dnative -DskipTests`, then quickstart.md sections 3–4.

- [X] T006 [US1] Show hub4j's own message when its status code is negative (`status(HttpException)`) in `src/main/java/net/zakkak/morning/github/actions/ActionsFetcher.java` (R1)
- [ ] T007 [P] [US1] Add a test to `src/test/java/net/zakkak/morning/github/actions/ActionsFetcherTest.java`: a WireMock response hub4j cannot read a status from (find the WireMock `Fault` or response that makes hub4j report code -1, and name it in the test) gives an error that contains hub4j's message and not `HTTP -1`; an ordinary 404 still reads `HTTP 404`
- [ ] T008 [P] [US1] Add a "Native executable" section to `README.md`: the two build commands and the executable's path from contracts/build.md, about 6 GB peak memory, the run-time `-Dkey=value` options, and the trust store (`-Djavax.net.ssl.trustStore=…`, Fedora and Debian paths from R6; verification is never disabled); link quickstart.md
- [ ] T009 [US1] Build natively (`./mvnw package -Dnative -DskipTests -Dquarkus.native.container-build=true`) and measure SC-001 (`time … summary --no-llm` over saved results, under 0.1 s); record the numbers in research.md R7 if they differ. Then check FR-003 both ways over one `morning.cache-dir` and `results/`: `ci` with the JVM jar, then a cached `ci` and `summary --no-llm` natively; and the reverse (native writes, JVM reads). Record the outcome in research.md R7

**Checkpoint**: the executable builds and runs `summary --no-llm` in under 0.1 s.

## Phase 4: User Story 2 - An offline native smoke test (P2)

**Goal**: `./mvnw verify -Dnative` runs every launch test against the executable, offline.

**Independent Test**: remove one registration, rerun: it fails; restore: it passes (SC-003).

- [X] T010 [US2] Add the test resource `src/test/java/net/zakkak/morning/cli/ForwardTestProperties.java`, which returns every `morning.*` system property and `user.home` (R4)
- [X] T011 [US2] Add `{CiCommand,PrsCommand,PrsVerdicts,ReviewsCommand,SummaryCommand}IT.java` in `src/test/java/net/zakkak/morning/cli/`, each `@QuarkusMainIntegrationTest @WithTestResource(ForwardTestProperties.class)` extending its `*Test` (R4)
- [ ] T012 [US2] Add `src/test/java/net/zakkak/morning/cli/ConfigCommandTest.java` (`@QuarkusMainTest`, own `morning.cache-dir`, GitHub base URLs pointing at a WireMock with no stubs that the test checks received no request): `--config examples/zakkak.yaml summary --no-llm` with an empty cache exits 0; `unknown-key.yaml`, `bad-enum.yaml` and `ci-bad-issue-keys.yaml` from `src/test/resources/config/` each exit 2 with the same message `ConfigLoaderTest` expects; no sentinel in any output (R5)
- [ ] T013 [US2] Add `src/test/java/net/zakkak/morning/cli/ConfigCommandIT.java`, as in T011, extending `ConfigCommandTest`
- [ ] T014 [US2] Run `./mvnw verify -Dnative -Dquarkus.native.container-build=true`: every `*IT` passes (about 70); then, for each of the 11 roots in turn, remove its annotation, rebuild, run every `*IT`, record which ITs fail, and restore (SC-003). A root whose removal fails no IT is a coverage gap: add a launch test that exercises it before closing this task. Record the table (root → failing ITs) in research.md R4

**Checkpoint**: US2 acceptance scenarios 1–3 hold.

## Phase 5: Polish & close-out

- [ ] T015 [P] Write `docs/adr/0011-native-registration-roots.md`: decision (roots with `registerFullHierarchy`, resource includes, native ITs as the guard), consequences (a new root needs the annotation; only `./mvnw verify -Dnative` catches a miss), alternatives from R2 (name list, `-H:Preserve`, Jackson annotations for their side effect, a custom extension) and R4 (a `ProcessBuilder` test, a separate smoke config)
- [ ] T016 [P] Update `docs/architecture.md`: the native build in the build/CI part, the "Implemented" column, and a link to ADR-0011
- [ ] T017 [P] Add to `AGENTS.md`: the native commands under "Commands"; lessons: `@QuarkusMainIntegrationTest` forwards only `quarkus.*` properties (use `ForwardTestProperties`), launched artifacts run the `prod` profile unless `quarkus.test.integration-test-profile` is set, a new JSON-bound root needs `@RegisterForReflection(registerFullHierarchy = true)` and a new run-time resource needs the includes, the executable carries the build JDK's CA certificates
- [ ] T018 [P] Mark ROADMAP item 5 done in `ROADMAP.md`
- [ ] T019 SC-004: the maintainer runs `all --explain` natively against live GitHub with the LLM (quickstart.md section 4); record the outcome in research.md. Needs the maintainer's key: stop before it.
- [ ] T020 Final checks: `./mvnw verify` passes without Mandrel and takes about as long as before, 352+ tests in about 39 s (FR-006); `strings` on `target/morning-1.0.0-SNAPSHOT-runner` contains no token or key value, only the redaction pattern (FR-008); the repo and the branch's commit messages name no LLM endpoint, proxy product or vendor (the maintainer's list)

## Dependencies & Execution Order

- Phases 1–2 and T006, T010, T011 are done.
- T005, T007, T008, T012 can start now, in parallel (different files).
- T013 needs T012. T014 needs T012–T013 (and T005, so the verify covers the final code). T009 can share T014's native build.
- T015–T018 can run in parallel after T014; T019 after T009; T020 last.
- US1 and US2 are independent except that both use the native build.

## Parallel Example

```text
T005 Javadoc on roots | T007 ActionsFetcherTest | T008 README | T012 ConfigCommandTest
then T015 ADR | T016 architecture | T017 AGENTS.md | T018 ROADMAP
```

## Implementation Strategy

1. MVP (US1): already working since the spike; T007–T009 finish its tests, docs and measurement.
2. US2: T012–T014 complete and verify the smoke test.
3. Close-out: T015–T018, then the maintainer's live run (T019), then T020.
4. Commit locally per task or small group; no push.
