package net.zakkak.morning.prs;

import java.util.Locale;

/**
 * The LLM's verdict on whether a failing check is caused by my change (US2, FR-009), or why there
 * is none. {@code source}, {@code related}, {@code confidence} and {@code reason} are set only
 * when {@code ANALYSED}.
 */
public record Relatedness(State state, Source source, Related related, Confidence confidence, String reason) {

    public enum State {
        ANALYSED("analysed"),
        /** {@code --no-llm}, the LLM disabled, or a rule classified the check. */
        NOT_ANALYSED("not analysed"),
        NOT_ANALYSED_BUDGET("not analysed (budget)"),
        /** The log expired, or the check has no text (research R13, R14). */
        NOT_ANALYSED_NO_LOG("not analysed (no log)"),
        /** The answer could not be read (research R16); other signatures are unaffected. */
        NOT_ANALYSED_UNREADABLE("not analysed (unreadable answer)"),
        /** After the run's first provider error. */
        NOT_ANALYSED_LLM_ERROR("not analysed (LLM error)");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum Source {
        FRESH, CACHED
    }

    public enum Related {
        RELATED("related"), NOT_RELATED("not related"), UNSURE("unsure");

        private final String label;

        Related(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum Confidence {
        LOW, MEDIUM, HIGH
    }

    public static final Relatedness NOT_ANALYSED = of(State.NOT_ANALYSED);

    public Relatedness {
        if (state != State.ANALYSED) {
            source = null;
            related = null;
            confidence = null;
            reason = null;
        } else if (related == null || confidence == null) {
            throw new IllegalArgumentException("an analysed verdict needs related and confidence");
        }
    }

    public static Relatedness of(State state) {
        return new Relatedness(state, null, null, null, null);
    }

    public static Relatedness analysed(Source source, Related related, Confidence confidence, String reason) {
        return new Relatedness(State.ANALYSED, source, related, confidence, reason);
    }

    public boolean analysed() {
        return state == State.ANALYSED;
    }

    /** Research R19: only "not related" with high confidence counts as unrelated. */
    public boolean confidentlyUnrelated() {
        return related == Related.NOT_RELATED && confidence == Confidence.HIGH;
    }

    /** {@code related (high)}, or the state's label. */
    public String label() {
        return analysed() ? related.label() + " (" + confidence.name().toLowerCase(Locale.ROOT) + ")" : state.label();
    }
}
