# Research: Native executable built with Mandrel

All findings were checked on this branch (2026-11-26/27), with Mandrel 25.0.5 (JDK 25) and
Quarkus 3.40.1.2: a local Mandrel build by the maintainer, and container builds here.

## R1. The spike: what broke natively

Every section ran natively against live GitHub after three fixes (commits on this branch):

| Symptom | Cause | Fix |
|---|---|---|
| `Cannot construct instance of CiStatusSection$Tracking` | Jackson builds records by reflection; the native image keeps it only for registered classes. `@JsonSubTypes` registers the four section types, not what they contain. | Register the roots (R2). |
| `missing GraphQL document /graphql/my-prs.graphql` | Classpath resources are left out unless listed. | `quarkus.native.resources.includes=graphql/**,prompts/**` |
| `cannot list workflow runs …: HTTP -1` | hub4j reports -1 when it read no status, and its own message only repeats the -1. | Show the deepest cause when the code is negative, for example `SocketException: Connection reset` (useful on the JVM too; `ActionsFetcherTest`). |
| `SSLHandshakeException` (one machine only) | The image carries the build JDK's CA certificates; a TLS-intercepting proxy's CA is not among them. | Pass the system trust store at run time (R6). |

A real LLM `prs` run then worked natively (2 calls, 7 cached; 2026-11-26).

## R2. Registration: `registerFullHierarchy` on the roots

- **Decision:** `@RegisterForReflection(registerFullHierarchy = true)` on the 11 types where
  Jackson starts reading or writing:
  - config: `ConfigFile`, `MyPrsSection`, `CiStatusSection`, `ReviewCandidatesSection`,
    `SummarySection`;
  - cache and saved results: `Entries` (its nested records follow), `SavedResult`;
  - LLM inputs, serialized for the prompt and the cache key: `CiRootCauseInput`,
    `ReviewHintInput`, `SummaryInput`, `PrRelatednessInput`.
- **How it works:** Quarkus registers the class and walks field types, zero-argument method return
  types (record accessors), generic type arguments and nested classes
  (`ReflectiveHierarchyStep`). It does not walk from an interface to its implementations, so each
  section record is its own root.
- **Already registered by others:** the AI-service return types (the LLM verdict records), by
  quarkus-langchain4j.
- **Checked:** the generated `reflect-config.json` contains every type Jackson uses. Of a first,
  hand-kept list of 48 records and enums, 12 were never JSON-bound (`summary.*`, `LlmError`,
  `LlmUsage`, `CacheStore.Kind`, `ConfigError`).
- **Not registered, on purpose:** `CiRootCauseVerdict.Confidence`, a plain enum inside an LLM
  output. Jackson reads enum constants without reflection; `CiCommandIT` proves it (R4).
- **Alternatives:**
  - one class listing every type by name: 48 entries, out of date at the next new record, and
    its guard test checked the wrong thing (every record in a package, not every JSON-bound one);
  - `-H:Preserve=package=…` (available in Mandrel 25): one line, but experimental and keeps every
    class of the package;
  - adding Jackson annotations (`@JsonCreator`) only for their registration side effect: hides
    the reason;
  - a build step in a custom extension: too much machinery for 11 annotations.
- **Consequence:** a new root (a cache entry outside `Entries`, a fifth LLM input) needs the
  annotation. Only a native run catches a miss, hence R4. Recorded in ADR-0011.

## R3. Resources

`graphql/**` (queries, through `GraphQLQueries`) and `prompts/**` (LLM prompts) are the only
resources read at run time. `application.properties` is handled by Quarkus. Keep the includes in
`application.properties`, next to the other build settings.

## R4. Native smoke test: the existing launch tests, as `*IT`

- **Decision:** one `@QuarkusMainIntegrationTest` subclass per `@QuarkusMainTest` class
  (`CiCommandIT extends CiCommandTest`, and so on: 5 classes, 65 tests). The pom already skips
  `*IT` (`skipITs=true`) and the `native` profile turns them on, so `./mvnw verify -Dnative`
  builds the executable and runs them; the default `./mvnw verify` is unchanged.
- **The property gap:** the launch tests set `morning.*` system properties in the test JVM
  (WireMock URLs, the cache directory, the clock, the key variable). Quarkus forwards only
  `quarkus.*` properties to a launched artifact, plus what test resources return, and it starts
  test resources for every launch. `ForwardTestProperties`, a test resource, returns the current
  `morning.*` properties (and `user.home`), so each launch sees what its test set.
- **Environment:** the launched process inherits failsafe's environment, so failsafe gets the
  same sentinels as surefire (`GITHUB_TOKEN`, empty `GH_TOKEN`, `MORNING_TEST_LLM_KEY`) and
  excludes the real LLM key variable.
- **Profile:** a launched artifact runs with the `prod` profile by default, where the `%test.`
  safety URLs (`localhost:1`) don't apply. `quarkus.test.integration-test-profile=test` restores
  them.
- **Checked:** all 65 tests pass against the native executable (about 13 s of test time after a
  native build of about 1 min locally, 3 min in a container). Removing `CiStatusSection`'s
  annotation fails 14 of `CiCommandIT`'s 17 tests with the spike's original error.
- **Every root, checked (2026-11-27, T014):** with `ConfigCommandIT`, 69 tests pass natively (358
  JVM tests). Removing each root's annotation in turn and rerunning every IT:

  | Root removed | Failing ITs |
  |---|---|
  | `ConfigFile` | `ConfigCommandIT` (only the reference config has an `llm:` block, `LlmSettings`) |
  | `MyPrsSection` | none |
  | `CiStatusSection` | `CiCommandIT`, `ConfigCommandIT`, `PrsVerdictsIT` |
  | `ReviewCandidatesSection` | none |
  | `SummarySection` | `ConfigCommandIT`, `SummaryCommandIT` |
  | `Entries` | `CiCommandIT`, `PrsVerdictsIT`, `ReviewsCommandIT`, `SummaryCommandIT` |
  | `SavedResult` | every IT that saves results (5 classes) |
  | `CiRootCauseInput` | `CiCommandIT`, `PrsVerdictsIT` |
  | `ReviewHintInput` | `ReviewsCommandIT` |
  | `SummaryInput` | `SummaryCommandIT` |
  | `PrRelatednessInput` | `PrsVerdictsIT` |

  `MyPrsSection` and `ReviewCandidatesSection` are parsed natively by `PrsCommandIT` and
  `ReviewsCommandIT` without their annotation: both are flat records (strings, lists, maps of
  scalars), and Quarkus registers `@JsonSubTypes` targets themselves. Their annotations are
  redundant today and kept so that a nested record added later is registered (the walk covers
  it). SC-003 was reworded for this (2026-11-27): it holds for the 9 roots the application depends on.
- **Coverage (spec US2):** every section type, including the nested `tracking` block
  (`ci-e2e.yaml`); `prs` verdicts and `all` (`PrsVerdictsTest`); a CI root cause with its enum and
  a cached second run (`CiCommandTest`); `reviews --explain`; the `summary` ranking; the sentinel
  checks (SC-003 of 001–004). The missing piece is the reference config itself and config
  errors, which only `ConfigLoaderTest` (in-JVM) checks: add a small launch test (R5).
- **Parity (spec SC-002):** the ITs run the same assertions on the same fixtures as the JVM
  tests, so equal output and exit codes are checked by construction; no separate diff harness.
- **Alternatives:** a plain JUnit test that starts the executable with `ProcessBuilder` (full
  control, but duplicates every fixture setup); a dedicated smoke config with new fixtures (less
  coverage, more to maintain).

## R5. Config launch test

`ConfigCommandTest` (`@QuarkusMainTest`) and `ConfigCommandIT`:
- `--config examples/zakkak.yaml summary --no-llm` with an empty cache: the reference config
  loads, no request is made;
- three invalid configs (`unknown-key.yaml`, `bad-enum.yaml`, `ci-bad-issue-keys.yaml`): the
  same message and exit code 2 as on the JVM. These exercise the YAML parser's error paths and Bean
  Validation natively.

## R6. Building, and the trust store

- **Build:** `./mvnw package -Dnative -DskipTests` with a local Mandrel (`GRAALVM_HOME` or
  `native-image` on `PATH`); add `-Dquarkus.native.container-build=true` to build in Quarkus's
  default Mandrel builder container (JDK 25 for this Quarkus release). The executable is
  `target/morning-1.0.0-SNAPSHOT-runner`. Peak memory 6–10 GB (9.9 GB in a container build on 2026-11-27); about 1 min locally, 2 min in a container for `verify -Dnative`.
- **Trust store:** the executable uses the CA certificates of the JDK that built it. Behind a
  TLS-intercepting proxy, pass the system store at run time, for example
  `-Djavax.net.ssl.trustStore=/etc/pki/ca-trust/extracted/java/cacerts` (Fedora; Debian:
  `/etc/ssl/certs/java/cacerts`). Verification is never disabled.
- **Run-time options:** `-Dkey=value` arguments before the subcommand work as on the JVM's
  `java -D…` (Quarkus reads them as system properties in native mode).

## R7. Startup and memory

`morning summary --no-llm` over saved results, three runs each: native 0.02–0.03 s and 57 MB peak;
JVM 0.59–0.64 s and 170 MB. Network-bound commands are dominated by GitHub (`reviews` 48 s
natively).

Rechecked 2026-11-27 on the final build: native 0.03 s and 58 MB, JVM 0.64–0.66 s and 166–173 MB.

**JVM and native share files (FR-003, 2026-11-27):** with one cache directory, a JVM `ci --no-llm`
against live GitHub, then a native one (which continued from the window the JVM saved in
`state.json`), and the reverse; `summary --no-llm` read the other build's `results/` both ways.
All exit 0. `strings` on the executable finds no token or key, only the redaction patterns (FR-008).

## R8. Live native run (SC-004, T019)

2026-11-27, by the maintainer: the native executable ran `all --explain` with
`examples/zakkak.yaml` against live GitHub and the LLM. Every section rendered, with no
native-specific error:
- `my-prs`: 16 PRs, 10 relatedness verdicts (1 call, 9 cached);
- `ci-status`: no failed jobs in the window, the all-green line;
- `review-candidates`: 4 of 339 PRs with `--explain` hints (1 call, 3 cached), and the "Blocked on
  their authors" line;
- `summary`: 10 ranked items (1 call).

In total: 3 calls, 12 cached, 5,588 input and 708 output tokens. The 12 cached answers came from earlier runs
in the same cache directory.
