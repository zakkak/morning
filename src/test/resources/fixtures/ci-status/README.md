# ci-status fixtures

These fixtures have the same shapes as graalvm/mandrel's live REST and GraphQL responses,
recorded read-only on 2026-11-16 (specs/002-ci-status/research.md, R1). They are
hand-trimmed and sanitised: they contain no tokens, and IDs, timestamps and SHAs are
synthetic. `rest/` was generated once by a script; it is not regenerated at build time.
Absolute URLs use the placeholder `{{request.baseUrl}}`, which `CiFixtures` replaces with
the WireMock URL.

## Scenario

- **Clock:** pinned to `2026-11-16T08:00:00Z`, so the default 24h window starts at
  `2026-11-15T08:00:00Z`.
- **Listing:** `runs-window.json` holds runs created since `2026-11-14`, including the 24h
  slack.

| Run | Workflow (id) | Branch | Event | Conclusion | Role |
|---|---|---|---|---|---|
| 1001 | Nightly CI (100) | default | schedule | failure | latest; compared with 1000 |
| 1000 | Nightly CI (100) | default | schedule | failure | previous (updated before the window) |
| 999 | Nightly CI (100) | default | schedule | success | older, only in the branch listing |
| 1002 | Nightly CI (100) | default | push | skipped | whole-run skipped: ignored |
| 1004 | Nightly CI (100) | mandrel/25.0 | schedule | failure | second branch, same Q IT Main signature, no previous run |
| 1003 | Repo Sync (300) | default | schedule | success | green footer |
| 1005 | Bi-weekly CI (400) | default | schedule | cancelled | whole-run cancelled: cancelled footer |
| 1006 | Mandrel-Quarkus tests (200) | fork-branch | pull_request | failure | fork (`zakkak/mandrel`): ignored |
| 1007 | Weekly CI (500) | default | schedule | in progress | ignored |

Jobs of 1001 (prefix `Q main G 25 latest / `) compared with 1000:

| Job | 1001 | 1000 | Expected |
|---|---|---|---|
| …Resolve Version and Generate Matrix (10011) | success | success | inputs job: issue-number 898 (graalvm/mandrel), mandrel-it-issue-number 366 |
| Q IT Main (10012) | failure | failure, same signature | seen before → graalvm/mandrel#898 |
| Q IT Misc (10013) | failure (BarResourceTest) | failure (FooResourceTest) | seen before, different failure → #898 |
| Q Mandrel IT (10014) | failure | success | new → Karm/mandrel-integration-tests#366 |
| Q IT Security (10015) | success | failure | fixed: no row |
| Q IT Extra (10016) | cancelled | — | not a failure |
| `Get JDK ${{ inputs.jdk }}` (10017) | skipped | — | ignored |
| Q IT Main 2 (10018), Q IT Main 3 (10019) | failure, same signature as 10012 | — | new; the two collapse into one row |
| Native build cleanup (10020) | failure, log 410 | success | new, log unavailable; matches no tracking entry → none |

Job 10041 (`Q 25.0 / Q IT Main`, run 1004) has the same signature as 10012. Run 1004 has
no inputs job and its own log has no keys, so it has no tracked issue.
