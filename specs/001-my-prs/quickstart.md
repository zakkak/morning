# Quickstart / validation: 001-my-prs

## Prerequisites

- JDK 25. Maven is not needed, because the project ships the `./mvnw` wrapper.
- For live runs only: a GitHub token in `GITHUB_TOKEN` or `GH_TOKEN`, or a `gh auth login`.

## Automated validation (no network)

```bash
./mvnw verify
```

This must pass, and it covers:

- spec 001 US1 scenarios 1–5 and US3 scenarios 1–4, against WireMock fixtures;
- ArchUnit rules: GraphQL client confinement, the hub4j confinement placeholder, no
  mutation documents;
- GraphQL schema validation of `src/main/resources/graphql/*.graphql`;
- SC-001: the fixture run asserts `apiRequests <= 3`;
- SC-003: the token sentinel value never appears in stdout, stderr or logs.

## Manual validation (live, read-only)

```bash
mkdir -p ~/.config/morning && cp examples/zakkak.yaml ~/.config/morning/config.yaml
java -jar target/quarkus-app/quarkus-run.jar prs                  # tty table
java -jar target/quarkus-app/quarkus-run.jar prs --format md      # markdown
java -jar target/quarkus-app/quarkus-run.jar prs --format json | jq '.apiRequests'   # expect <= 3
java -jar target/quarkus-app/quarkus-run.jar prs --width 60       # rows wrap, nothing truncated
java -jar target/quarkus-app/quarkus-run.jar --config /nonexistent prs; echo $?   # expect 2
```

Expected:

- PRs with changes requested come first.
- PRs with failing checks that don't also fail on base come second.
- Within each group, the oldest update comes first.

## US2: relatedness verdicts (plan of 2026-11-26)

Automated (`./mvnw verify`, WireMock for GitHub and the LLM, as `CiCommandTest` does):

- US2 scenario 1: two checks with the same signature in one PR make **one** LLM call; the cell
  shows `<verdict> (<confidence>) [1]` and the reason is listed under `Verdicts (LLM):`.
- US2 scenario 2: a second run makes **no** LLM call and no log download (cached verdict and
  excerpt).
- US2 scenario 3: a `NOT_RELATED` + `HIGH` verdict moves the PR out of the CI-failure group and
  drops `fix CI`; `MEDIUM` or `UNSURE` keeps it there; `--no-llm` keeps the US1 order.
- Edge cases: expired log (410) → `not analysed (no log)`; unreadable answer → that row only;
  provider error (401) → one message, table printed, exit 1; over budget → `not analysed
  (budget)` and a note.
- `prs` without the key exits 2; with `--no-llm` it makes no LLM call and no log download.
- `getPrDiff` refuses a path outside the PR's files and a second call.
- SC-003: neither sentinel (GitHub token, LLM key) appears in output, logs or any recorded
  LLM request body.
- `summary` leaves a HIGH "not related" PR out of `my-ci-failures`.

Manual (live, read-only; key supplied by the maintainer):

```bash
java -jar target/quarkus-app/quarkus-run.jar prs                       # verdicts, then the LLM line
java -jar target/quarkus-app/quarkus-run.jar prs                       # again: all cached, 0 calls
java -jar target/quarkus-app/quarkus-run.jar prs --format json | jq '[.prs[].failures[].verdict.state] | group_by(.) | map({(.[0]): length}) | add'
java -jar target/quarkus-app/quarkus-run.jar all                       # prs verdicts first, then CI root causes
```

Expected: on the 2026-11-26 data, about 10 calls on the first run (research R12), 0 on the second.
