package net.zakkak.morning.llm;

/**
 * The first LLM failure of a run (FR-006c).
 *
 * @param detail an HTTP status or a cause; never request or response bodies
 */
public record LlmError(Kind kind, String detail) {

    public enum Kind {
        KEY_REJECTED,
        UNREACHABLE,
        REQUEST_FAILED
    }

    /** The stderr message, without the {@code morning: } prefix (contracts/cli.md). */
    public String message() {
        return message("root causes");
    }

    /** @param rest what is left unanalysed, for example {@code "root causes"} or {@code "hints"} */
    public String message(String rest) {
        return switch (kind) {
            case KEY_REJECTED -> "LLM API key rejected (" + detail
                    + "). Check QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY, or pass --no-llm.";
            case UNREACHABLE -> "LLM provider unreachable (" + detail + "). Check the network, or pass --no-llm.";
            case REQUEST_FAILED -> "LLM request failed (" + detail + "); remaining " + rest + " not analysed.";
        };
    }
}
