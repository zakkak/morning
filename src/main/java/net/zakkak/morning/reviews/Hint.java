package net.zakkak.morning.reviews;

/**
 * The {@code --explain} note of a row (research R7). Labelled as LLM output, with no confidence
 * (constitution 1.0.2: a hint is not a verdict).
 *
 * @param text the note, for {@code ANALYSED} and {@code CACHED}; null otherwise
 */
public record Hint(State state, String text) {

    public enum State {
        ANALYSED, CACHED, NOT_ANALYSED, BUDGET, LLM_ERROR
    }

    public static final Hint NOT_ANALYSED = new Hint(State.NOT_ANALYSED, null);
    public static final Hint BUDGET = new Hint(State.BUDGET, null);
    public static final Hint LLM_ERROR = new Hint(State.LLM_ERROR, null);

    /** The cell text (contracts/cli.md). */
    public String label() {
        return switch (state) {
            case ANALYSED, CACHED -> text;
            case NOT_ANALYSED -> "not analysed";
            case BUDGET -> "not analysed (budget)";
            case LLM_ERROR -> "not analysed (LLM error)";
        };
    }
}
