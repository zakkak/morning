# Quickstart / validation: 002-ci-status

## Prerequisites

- JDK 25; use `./mvnw`.
- **Live runs:** a GitHub token, as in 001.
- **Live LLM runs only:** `QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY`. Without it, `morning ci`
  exits with code 2 and asks for the key or `--no-llm`. `morning ci --no-llm` and
  `morning prs` work without it. Use an API key; OAuth tokens are rejected (401). For an
  Anthropic-compatible proxy, set `QUARKUS_LANGCHAIN4J_ANTHROPIC_BASE_URL=https://host/v1`
  (scheme and `/v1` required; a trailing slash is optional).

## Automated validation (no network)

```bash
./mvnw verify
```

It must pass. It covers the following (fixtures under `src/test/resources/fixtures/ci-status/`
are sanitised from the 2026-11-16 Mandrel recordings, research R1):

- **US1:**
  - two consecutive Nightly runs: one job fails in both with the same signature ("seen before"),
    one fails in both with different signatures ("seen before, different failure"), one is new,
    and one is fixed;
  - the same signature on two branches and in two sections gives one analysis;
  - a fork run is ignored;
  - the `branches`, `workflows` and `events` filters;
  - with no saved state the window is 24h, and `--since` overrides it;
  - a whole-run skipped push run and a cancelled run are ignored, and the comparison falls back
    to the previous real run;
  - a cancelled-only group appears in the footer.
- **US2:**
  - the tracking issue is resolved from logged inputs (inputs job, own-log fallback, `repo-key`
    and fixed `repo`);
  - the five status rules, plus referenced PRs;
  - a job matching no `jobs` entry shows "none".
- **US3, with the Anthropic API stubbed in WireMock:**
  - one call per unmatched signature, including one `tool_use` round trip;
  - the second run is served from the cache (SC-001: 0 calls);
  - a tool call for a foreign job ID or repo is refused, and WireMock shows no request for it;
  - `--no-llm`;
  - the budget order with `--max-llm-calls=1`;
  - LLM errors, each with its own message, exit code 1, the tables still rendered, and no
    further LLM call:
    - Anthropic stub returns 401 → "key rejected";
    - connection refused (stub stopped) → "provider unreachable";
    - 500 after retries → "request failed";
  - with no key: `ci` exits with code 2 and the key message, and makes no API request;
    `ci --no-llm`, `prs`, and `ci --max-llm-calls=0` succeed.
- **Edge cases:**
  - a 410 log uses the cached excerpt, else "log unavailable";
  - a 404 repository gives a section error and exit code 1, and the other section is still
    rendered.
- **SC-002:** exactly 2 GraphQL requests per section for tracking and status (`apiRequests.graphql`).
- **Security:**
  - the token sentinel and an `sk-ant-` sentinel never appear in stdout, stderr or the LLM
    request bodies;
  - redaction is applied to the tool results.
- **ArchUnit:** the hub4j method allowlist (no mutators), hub4j confined to `github.actions`, and
  only the two client producers read the token.
- **Unit tests:**
  - signature normalisation on the saved excerpts;
  - the updater's prefix and job mapping;
  - the reference extractor (URLs, `o/r#N`, `#N`, ignored inside `<details>` and fences and on
    `#issuecomment-` anchors);
  - status rules.

## Manual validation (live, read-only)

```bash
./mvnw package -DskipTests
J="java -jar target/quarkus-app/quarkus-run.jar --config examples/zakkak.yaml"
time $J ci --no-llm --since 24h                    # SC-003: under 60 s
env -u QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY $J ci; echo $?          # expect the key message, 2
env -u QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY $J ci --no-llm; echo $? # expect a full table, 0
$J ci --no-llm --since 7d --format json | jq '.apiRequests, .groups[].failures[].novelty'
$J ci --since 3d                                    # with an LLM key: root causes shown
$J ci --since 3d --format json | jq '.llm'          # second run: calls 0, cachedHits > 0 (SC-001)
$J ci --section "Mandrel CI" --max-llm-calls 1      # one analysed, rest "not analysed (budget)"
```

Check by hand against the Actions UI and the tracking issues:

- every failed job in the window has a row;
- the "seen before" markings match the previous run of the same workflow and branch;
- the tracking issues match the bot's comments (Nightly → graalvm/mandrel#898; Mandrel IT jobs →
  Karm/mandrel-integration-tests#366);
- the known-issue statuses match GitHub.

Record the timings and request counts in `research.md` (R11), as 001 did.
