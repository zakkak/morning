# Implementation Plan: Native executable built with Mandrel

**Branch**: `005-native-executable` | **Date**: 2026-11-27 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/005-native-executable/spec.md` (approved 2026-11-26)

## Summary

`morning` builds and runs as a native executable. The spike's three fixes are already on this
branch (reflection roots, resource includes, the hub4j message). This feature finishes the job:

1. **Smoke test:** every existing launch test also runs against the executable, as an `*IT`
   subclass, with `./mvnw verify -Dnative`. A test resource forwards the tests' `morning.*`
   properties to the launched binary (R4). A new config launch test covers the reference config and
   config errors (R5).
2. **Docs:** the build command (local Mandrel or container), the trust store, and how to register
   a new JSON-bound type (R6).
3. **Records:** ADR-0011 (registration roots and native testing), architecture, AGENTS.md lessons.

The prototype of step 1 is already validated: 65 of 65 tests pass natively, and removing one
registration fails them (R4).

## Technical Context

**Language/Version**: Java 25; Mandrel 25.0.5 (JDK 25) for the native build

**Primary Dependencies**: no new ones. Quarkus 3.40.1.2 (`quarkus-junit` provides
`@QuarkusMainIntegrationTest`), WireMock, failsafe (already in the pom).

**Storage**: unchanged (cache directory, `results/`).

**Testing**: `./mvnw verify` as before (no Mandrel needed); `./mvnw verify -Dnative` adds the
native build and the `*IT` classes.

**Target Platform**: Linux x86-64 (native); the JVM build as before.

**Project Type**: CLI

**Performance Goals**: SC-001, `summary --no-llm` under 0.1 s natively (measured 0.03 s, R7).

**Constraints**: no network in tests; secrets rules unchanged; TLS verification on.

**Scale/Scope**: 11 registration roots, 6 IT classes, about 70 native tests.

No `NEEDS CLARIFICATION` remains.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principle / constraint | How this plan complies | Status |
|---|---|---|
| I. Deterministic first | No behaviour change. | ✅ |
| II. LLM isolation | No change to what the LLM sees; the ITs keep the sentinel checks. | ✅ |
| III. Read-only | No new GitHub interaction. | ✅ |
| IV. Token frugality | Unchanged. | ✅ |
| V. Offline without an LLM | Unchanged; `--no-llm` paths are part of the ITs. | ✅ |
| VI. Simplicity and reuse | Reuses the 65 launch tests and their fixtures instead of new ones; uses Quarkus's own registration walk and IT support; no new dependency. | ✅ |
| Secrets | Only sentinels reach the launched binary (failsafe environment, test properties); the real LLM key variable is excluded, as in surefire. | ✅ |
| TLS | Verification stays on; the docs pass a trust store, never disable checks (FR-007). | ✅ |
| Tests without network | The `test` profile keeps the `localhost:1` safety URLs for the ITs (R4). | ✅ |
| Definition of done | ADR-0011, architecture, ROADMAP, AGENTS.md lessons are tasks. | ✅ |

Post-design re-check: unchanged, all ✅.

## Project Structure

### Documentation (this feature)

```text
specs/005-native-executable/
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/build.md
└── tasks.md             # $speckit-tasks
```

### Source Code (repository root)

```text
pom.xml                                   # failsafe: sentinel environment (done in research)
src/main/resources/application.properties # resource includes (spike), IT profile (research)
src/main/java/net/zakkak/morning/
├── config/{ConfigFile,MyPrsSection,CiStatusSection,ReviewCandidatesSection,SummarySection}.java  # roots (spike)
├── cache/{Entries,SavedResult}.java                                                              # roots (spike)
├── llm/{CiRootCauseInput,ReviewHintInput,SummaryInput,PrRelatednessInput}.java                   # roots (spike)
└── github/actions/ActionsFetcher.java                                                            # HTTP -1 message (spike)
src/test/java/net/zakkak/morning/cli/
├── ForwardTestProperties.java            # research prototype, kept
├── {Ci,Prs,Reviews,Summary}CommandIT.java, PrsVerdictsIT.java   # research prototype, kept
├── ConfigCommandTest.java                # new (R5)
└── ConfigCommandIT.java                  # new
docs/adr/0011-native-registration-roots.md  # new
docs/architecture.md, README.md, AGENTS.md  # updated
```

**Structure Decision**: no new packages. Native-only test code is the thin `*IT` subclasses and
one test resource, next to the tests they reuse.

## Design notes

- **Where registrations live:** on the root type itself, so whoever adds a field sees it. The
  Javadoc of `Entries` and of each `*Input` says why the annotation is there.
- **A new JSON-bound type:** if it is reachable from a root, nothing to do; if it is a new root,
  annotate it. AGENTS.md says so, and `./mvnw verify -Dnative` catches a miss.
- **The HTTP -1 fix** has no JVM test yet: add one to `ActionsFetcherTest` (a WireMock response
  that hub4j cannot read).

## Complexity Tracking

None.
