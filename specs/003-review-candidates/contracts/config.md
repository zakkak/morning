# Contract: `review-candidates` configuration

This extends `specs/001-my-prs/contracts/config.md`. The type already parses (001); 003 adds
`explain-top` and the validation below.

```yaml
morning:
  sections:
    - type: review-candidates
      name: Quarkus native-image reviews   # optional; default "review-candidates <repo>"
      repo: quarkusio/quarkus              # required
      labels: [area/native-image, area/mandrel]       # case-insensitive, exact
      paths:                                # git-style globs (research R3)
        - "**/graal/**"
        - "**/*Substitution*.java"
      title-keywords: [native, mandrel]     # case-insensitive substring
      on-hold-labels: [triage/needs-rebase, triage/on-ice]
      weights:                              # optional; any subset, signed
        review-requested: 4
        re-review: 4
        ci-green: 2
        approved-awaiting-more: 1
        small: 1
        mergeable: 1
        age: 1
        on-hold: -3
      explain-top: 5                        # optional, 1–20; used only with --explain
      related-repos: []                     # parsed; unused in 003
```

## Errors (exit code 2, before any API call)

| Case | Message |
|---|---|
| no `labels`, `paths` or `title-keywords` | `morning.sections[i]: section has no interests` |
| unknown weight | `morning.sections[i].weights.<key>: unknown weight; expected one of: review-requested, re-review, …` |
| non-finite weight | `morning.sections[i].weights.<key>: must be a finite number` |
| `explain-top` out of range | `morning.sections[i].explain-top: must be between 1 and 20` |
| invalid glob (e.g. empty) | `morning.sections[i].paths[j]: invalid glob` |
