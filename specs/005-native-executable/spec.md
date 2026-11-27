# Feature Specification: Native executable built with Mandrel

**Feature Branch**: `005-native-executable`

**Created**: 2026-11-26

**Status**: Approved 2026-11-26

**Input**: User description: "Build `morning` as a native executable with Mandrel, for fast
startup and dogfooding." (ROADMAP item 5)

## Background: the spike of 2026-11-26

A spike (branch `spike-native`, now the start of this branch) built `morning` natively and ran
it against live GitHub. Every section worked after three fixes, and a real LLM `prs` run worked
(2 calls, 7 cached). What broke, and why the JVM build did not catch it:

- **Reflection.** The config failed to load: a nested config record (the `ci-status` tracking
  block) was not registered for reflection. The fix registers the 11 types where JSON reading
  and writing start (the config file, the four section types, the cache entries, the saved
  results and the four LLM inputs), together with everything reachable from them. The LLM
  library registers the LLM outputs itself.
- **Resources.** The checked-in GraphQL queries and prompts were missing from the executable.
- **Error message.** One GitHub client reported "HTTP -1" when it read no status, hiding the
  real cause. It now shows the client's own message (this helps the JVM build too).

A missing registration shows up only at run time, in the native executable, and only on the
code path that needs it. The JVM tests cannot catch it.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Build and run a native `morning` (Priority: P1)

I build `morning` as a single native executable with one documented command, using either a
local Mandrel or a Mandrel builder container. It behaves like the JVM build for every command
and option, and it starts almost instantly.

**Why this priority**: It is the feature: fast startup for a command run several times a day,
and dogfooding Mandrel on a real Quarkus application.

**Independent Test**: Build natively, then run every command of the reference config
(`prs`, `ci`, `reviews`, `summary`, `all`, with and without `--no-llm`) against the same
fixtures as the JVM build. Output and exit codes match.

**Acceptance Scenarios**:

1. **Given** a machine with Mandrel (or a container runtime), **When** I run the documented
   build command, **Then** I get one executable and nothing else is needed to run it.
2. **Given** the executable and the reference config, **When** I run any command, **Then** the
   output, exit code and saved files are the same as the JVM build's for the same inputs.
3. **Given** results and cache entries written by the JVM build, **When** the native
   executable runs (or the other way round), **Then** it reads them as its own.
4. **Given** an invalid config, a missing key or a GitHub error, **When** the native executable
   runs, **Then** it reports the same message and exit code as the JVM build.

---

### User Story 2 - An offline native smoke test (Priority: P2)

An opt-in test builds the native executable and runs it against stubbed GitHub and LLM
endpoints, with no network. It goes through every path that reads or writes JSON or loads a
resource, so a missing native registration fails the test instead of a morning run.

**Why this priority**: Without it, the next new cache entry or LLM input breaks the native
build silently, as the spike showed.

**Independent Test**: Remove one registration, run the smoke test: it fails and names the
command that broke. Restore it: the test passes.

**Acceptance Scenarios**:

1. **Given** the opt-in flag, **When** I run the build, **Then** the native executable is built
   and the smoke test runs it; **without** the flag, the normal build neither needs Mandrel nor
   takes longer.
2. **Given** stubbed GitHub and LLM endpoints, **When** the smoke test runs, **Then** it covers:
   every section type in one config (including nested blocks); `prs` with relatedness verdicts;
   `ci` with a root-cause verdict; `reviews --explain`; `summary` with the LLM ranking; `all`; and
   a second run served from the cache.
3. **Given** the smoke test, **When** it runs, **Then** no request leaves the machine, and
   neither the GitHub token sentinel nor the LLM key sentinel appears in any output.

---

### Edge Cases

- **TLS-intercepting proxy.** The executable carries the build JDK's CA certificates. Behind a
  proxy with its own CA, GitHub and LLM requests fail with a TLS handshake error. The documented
  fix is to pass the system trust store at run time; certificate verification is never disabled.
- **No local Mandrel.** The build falls back to a builder container when asked to.
- **Build resources.** The native build needs several GB of memory (6 GB peak in the spike);
  this is documented, not worked around.
- **A new JSON-bound type.** A new cache entry, LLM input or config block outside the
  registered types must be caught by the smoke test, and the docs say how to register it.
- **LLM output with an enum.** The CI root-cause verdict has a confidence enum that the LLM
  library did not register; the smoke test proves it is read correctly.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: The project MUST build a native executable with one documented command, with a
  local Mandrel or a Mandrel builder container.
- **FR-002**: The native executable MUST behave like the JVM build: the same commands and
  options, output, exit codes, error messages and saved files for the same inputs.
- **FR-003**: Cache entries and saved results MUST be interchangeable between the JVM build and
  the native executable.
- **FR-004**: Every JSON-bound type and every resource the application loads at run time MUST be
  available in the native executable, registered at the few places where JSON reading and
  writing start, not as a hand-kept list of every type.
- **FR-005**: An opt-in native smoke test MUST run the native executable offline against
  stubbed GitHub and LLM endpoints and cover the paths listed in User Story 2.
- **FR-006**: The default build (`./mvnw verify`) MUST NOT require Mandrel or a container and
  MUST NOT get slower.
- **FR-007**: TLS certificate verification MUST stay on in the native executable. The docs MUST
  explain how to supply a trust store at run time.
- **FR-008**: The secrets rules MUST hold unchanged: no token or key in output, logs or the
  executable itself.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: `morning summary --no-llm` over saved results finishes in under 0.1 s with the
  native executable (spike: 0.03 s and 57 MB, against 0.6 s and 170 MB for the JVM build).
- **SC-002**: Every command of the reference config gives the same output and exit code
  natively as on the JVM, on the smoke test's fixtures.
- **SC-003**: Removing any registration that the application depends on makes the smoke test
  fail. A registration that is redundant today (its type is already registered another way) is
  kept for the types it will reach later; it has nothing to catch until then.
- **SC-004**: A real morning run with the native executable (`morning all`, LLM included)
  completes without native-specific errors.

## Assumptions

- The maintainer builds on Linux x86-64. Other platforms are not tested.
- Distribution (where the executable is installed, a wrapper, releases) is ROADMAP item 8 and
  out of scope.
- The project has no CI pipeline of its own; the smoke test is run by the maintainer, for
  example before a merge that adds a JSON-bound type.
- Mandrel 25 (JDK 25) is used, as the stack requires Java 25.
