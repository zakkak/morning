# Quickstart: validating 004-daily-summary

## Offline

```bash
./mvnw verify
```

This covers:
- `SummaryBuilderTest`: categories, order, omitted categories, top 5 reviews;
- `ResultStoreTest`: save, failure keeps the last document, pruning, `--refresh` does not hide;
- `SummaryServiceTest`: ids only, unknown ids, left-out items, cache, budget, unreadable answers;
- `SummaryCommandTest` (WireMock):
  - US1 scenario 1: `summary --no-llm` makes no GitHub request;
  - scenario 2: `all` with one section failing;
  - scenario 3: an `order` that omits categories;
  - US2: exactly one call, input under about 3k tokens, a warm second run makes 0 calls;
  - FR-004: the LLM total line;
  - the sentinels.

## Live (read-only)

```bash
./mvnw package -DskipTests
java -jar target/quarkus-app/quarkus-run.jar --config examples/zakkak.yaml --no-llm      # all, rule list
java -jar target/quarkus-app/quarkus-run.jar --config examples/zakkak.yaml summary --no-llm
java -Dquarkus.langchain4j.anthropic.base-url=… -jar … --config examples/zakkak.yaml      # maintainer's key
java -Dquarkus.langchain4j.anthropic.base-url=… -jar … --config examples/zakkak.yaml      # again: 0 new calls
```

Expected:
- `summary` makes no GitHub request;
- the second LLM run makes no new calls;
- the LLM total is far below SC-002's 348k tokens.

Record the totals in research.
