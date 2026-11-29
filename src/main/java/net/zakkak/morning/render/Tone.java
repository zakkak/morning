package net.zakkak.morning.render;

/**
 * What a displayed value means for scanning (spec 006, "value class"). Views choose a tone; only
 * the {@code tty} renderer turns it into a style and a symbol, and only when colour is on
 * (006 research R3, R4). {@code md} and {@code json} never see tones.
 */
public enum Tone {
    DEFAULT("", null),
    GOOD("\u001b[32m", "✓"),
    WARN("\u001b[33m", "●"),
    BAD("\u001b[31m", "✗"),
    MUTED("\u001b[2m", null),
    HEADING("\u001b[1m", null);

    /** Ends every styled segment. */
    public static final String RESET = "\u001b[0m";

    private final String style;
    private final String symbol;

    Tone(String style, String symbol) {
        this.style = style;
        this.symbol = symbol;
    }

    /** The SGR prefix; empty for {@link #DEFAULT}. */
    public String style() {
        return style;
    }

    /** The status-cell symbol (one column wide), or null. */
    public String symbol() {
        return symbol;
    }

    /** {@code text} in this tone's style, closed with {@link #RESET}; unchanged when empty or DEFAULT. */
    String apply(String text) {
        return style.isEmpty() || text.isEmpty() ? text : style + text + RESET;
    }
}
