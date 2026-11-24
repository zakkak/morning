# Quickstart: validating 003-review-candidates

## Offline (always)

```bash
./mvnw verify
```

This covers:
- `ReviewsCommandTest` (WireMock GraphQL and Anthropic): spec US1 scenarios 1–8, the edge
  cases (paging over 300 PRs, too big, no interests), SC-001 request counting, and US2
  (`--explain` makes exactly `explain-top` calls; none without it; a second run is fully
  cached; the key sentinels are absent from all output and request bodies).
- `PathGlobTest`, `InterestMatcherTest`, `ScorerTest`, `MyReviewsTest`, `ConfigLoaderTest`, and
  `GraphQLQueriesTest` (502 retry).

## Live (read-only; the maintainer's token)

```bash
./mvnw package -DskipTests
java -jar target/quarkus-app/quarkus-run.jar --config examples/zakkak.yaml reviews
java -jar target/quarkus-app/quarkus-run.jar --config examples/zakkak.yaml reviews --format json \
  | jq '{scanned, n: (.candidates|length), requests: .apiRequests.graphql, hidden: .hiddenReviewed}'
```

Expected (compare with research R8):
- `scanned` matches the open non-draft PRs not authored by you, and `requests` ≤ 11 (SC-001).
- Your approved-on-head PRs are absent, and changes-requested PRs with newer commits show
  `re-review`.
- PRs over 100 files show `too big` and are listed only by label, keyword or review request.
- Exit code 0, and no LLM call: no LLM line, and no key needed.

With the LLM (the maintainer sets `QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY`):

```bash
java -jar target/quarkus-app/quarkus-run.jar --config examples/zakkak.yaml reviews --explain
java -jar target/quarkus-app/quarkus-run.jar --config examples/zakkak.yaml reviews --explain   # again
```

- The first run makes 5 calls (`explain-top` default). The second makes 0, all cached.
- Record the timings, request counts and relevance judgement (SC-002 baseline) in research.
