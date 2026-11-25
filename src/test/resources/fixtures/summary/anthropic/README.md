# Anthropic Messages API stub

`summary.json` is the canned `POST /v1/messages` response for the summary call in
`SummaryCommandTest`. It ranks i3, then i1, and names an unknown id `i99`, which must be ignored
with a warning. The other items go to "Not ranked by the LLM". 2,100 input and 400 output tokens.
