# Anthropic Messages API stubs

These are canned `POST /v1/messages` responses for `CiCommandTest`. They are matched on
distinctive text in the request body: each fixture signature has its own excerpt.

| Request body contains | Response |
|---|---|
| `AbnormalExitException`, with no `tool_result` yet | `watchdog-tool-use.json`: calls `moreLog(10012, 1, 15)` |
| `AbnormalExitException` and `tool_result` | `watchdog-verdict.json`: matches `oracle/graal#12345`, MEDIUM |
| `BarResourceTest` | `misc-verdict.json`: no match; a 4-sentence cause, cut to 3 |
| `RuntimesSmokeTest` | `it-verdict.json`: matches `Karm/mandrel-integration-tests#470`, HIGH |

`foreign-tool-use.json` calls `getIssue("evil/repo", 1)`, which must be refused.
