package net.zakkak.morning.ci;

/**
 * The root-cause column of a row (data-model.md, "State transitions").
 *
 * @param matchedIssue {@code owner/repo#N} or null; only when {@code state} is ANALYSED
 * @param text         at most 3 sentences; only when ANALYSED
 * @param confidence   LOW, MEDIUM or HIGH; only when ANALYSED
 */
public record RootCause(State state, Source source, String matchedIssue, String text, String confidence) {

    public enum State {
        ANALYSED(null),
        NOT_ANALYSED("not analysed"),
        NOT_ANALYSED_BUDGET("not analysed (budget)"),
        NOT_ANALYSED_LLM_ERROR("not analysed (LLM error)"),
        LOG_UNAVAILABLE("log unavailable");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum Source {
        FRESH,
        CACHED,
        MATCHED_PREVIOUS
    }

    public static final RootCause NOT_ANALYSED = new RootCause(State.NOT_ANALYSED, null, null, null, null);

    public static RootCause of(State state) {
        return new RootCause(state, null, null, null, null);
    }
}
