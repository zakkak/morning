# morning

A deterministic CLI for a configurable daily developer routine on GitHub:

- the state of your open PRs;
- CI status of the repositories you care about, with known-issue tracking;
- PRs matching your review interests, ranked by how fast you can unblock them;
- a prioritised summary.

You describe the routine in a YAML file
([example](examples/zakkak.yaml): Mandrel CI plus Quarkus native-image reviews). An LLM is
used only where judgement is needed. It never sees credentials and cannot write
anywhere.

**Status:** all four sections work: `morning prs`, `ci`, `reviews` and `summary`, or
`morning all` for the whole routine. `morning prs` also asks an LLM whether each failing check
the rules can't explain is caused by your change (pass `--no-llm` to skip it). See
[ROADMAP.md](ROADMAP.md).

```bash
./mvnw package -DskipTests
mkdir -p ~/.config/morning && cp examples/zakkak.yaml ~/.config/morning/config.yaml  # then adapt
java -jar target/quarkus-app/quarkus-run.jar prs
```

The GitHub token comes from `GITHUB_TOKEN`, `GH_TOKEN` or `gh auth token`. Needs JDK 25.

- Design: [docs/architecture.md](docs/architecture.md), with decisions in [docs/adr/](docs/adr/).
- Development: spec-driven with [GitHub Spec Kit](https://github.com/github/spec-kit).
  See [AGENTS.md](AGENTS.md).
