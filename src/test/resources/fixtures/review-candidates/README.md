# review-candidates fixtures

Hand-written in the shape of the live responses of 2026-11-24 (research R1, R8). The viewer is
`zakkak`; the test clock is `2026-11-24T08:00:00Z`; the section is `config/reviews-e2e.yaml`.

| PR | Exercises | Listed | Default score |
|---|---|---|---|
| 101 | label `area/native-image` (scenario 1); green, mergeable, small | yes | 2 + 1 + 1 + age 0.33 = 4.3 |
| 102 | path `**/graal/**` (scenario 2); identical to 101 except CI failing (scenario 7) | yes | 2.3 |
| 103 | keyword `mandrel` (scenario 3); one approval by someone else, review required; > 30 days | yes | 1 + 1 + 1 = 3.0 |
| 104 | review requested from me, no interest match (scenario 4); a team request is ignored | yes | 4 + 1 + age 0.03 = 5.0 |
| 105 | irrelevant: other label, other path, someone else's review request | no | — |
| 106 | label plus on-hold label `triage/on-ice` | yes | 2 + 1 + 1 + 0.13 − 3 = 1.1 |
| 107 | 300 files, path match only: too big, so no path matching | no | — |
| 108 | path match; my approval on the head commit (scenario 5) | hidden | — |
| 109 | path `**/nativeimage/**`; my change request on an older commit (scenario 6); a comment is ignored | yes, re-review | 4 + 2 + 0.47 = 6.5 |
| 110 | 303 files with label `area/mandrel`: listed and flagged too big | yes | age 1.0 |

Expected order: 109, 104, 101, 103, 102, 106, 110. Requests: 2 scan pages + 1 details = 3.

`scan-empty.json` is a repository where nothing is open.

`details-with-body.json` and `anthropic/` serve the `--explain` tests (US2); see
`anthropic/README.md`.
