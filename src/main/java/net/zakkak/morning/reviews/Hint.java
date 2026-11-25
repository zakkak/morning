package net.zakkak.morning.reviews;

import java.util.Locale;

/**
 * The {@code --explain} clause of a row (research R10): one short judgement the facts don't say,
 * for example "the red Kubernetes job is likely unrelated". It can be a verdict, so it is shown
 * with its confidence (constitution 1.0.2, Principle II).
 *
 * @param text the clause, for {@code ANALYSED} and {@code CACHED}; empty when the LLM had nothing to add
 * @param confidence LOW, MEDIUM or HIGH, for {@code ANALYSED} and {@code CACHED}
 */
public record Hint(State state, String text, String confidence) {

    public enum State {
        ANALYSED, CACHED, NOT_ANALYSED, BUDGET, LLM_ERROR, UNREADABLE
    }

    public static final Hint NOT_ANALYSED = new Hint(State.NOT_ANALYSED, null, null);
    public static final Hint BUDGET = new Hint(State.BUDGET, null, null);
    public static final Hint LLM_ERROR = new Hint(State.LLM_ERROR, null, null);
    public static final Hint UNREADABLE = new Hint(State.UNREADABLE, null, null);

    /**
     * The line under the facts (contracts/cli.md), labelled as LLM output; empty when the LLM had
     * nothing to add.
     */
    public String label() {
        return switch (state) {
            case ANALYSED, CACHED -> text == null || text.isBlank() ? ""
                    : "LLM (" + confidence.toLowerCase(Locale.ROOT) + "): " + text;
            case NOT_ANALYSED -> "LLM: not analysed";
            case BUDGET -> "LLM: not analysed (budget)";
            case LLM_ERROR -> "LLM: not analysed (LLM error)";
            case UNREADABLE -> "LLM: not analysed (unreadable answer)";
        };
    }
}
