# Anthropic Messages API stub

`hint.json` is the canned `POST /v1/messages` response for every `--explain` call in
`ReviewsCommandTest`: one note, 400 input and 30 output tokens.

`../details-with-body.json` is `details.json` plus `bodyText`. #101's body holds a fake `ghp_`
token, which must be redacted before it reaches the LLM. #106's body holds a prompt-injection
attempt, which the prompt declares as untrusted data.
