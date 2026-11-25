package net.zakkak.morning.summary;

import java.text.NumberFormat;
import java.util.Locale;

/** FR-004: the LLM use of the whole run. */
public record RunTotal(int calls, int cachedHits, long inputTokens, long outputTokens) {

    public static final RunTotal NONE = new RunTotal(0, 0, 0, 0);

    /** {@code LLM total: 3 calls (2 cached); 14,900 input / 1,020 output tokens} */
    public String line() {
        NumberFormat n = NumberFormat.getIntegerInstance(Locale.ROOT);
        n.setGroupingUsed(true);
        return "LLM total: " + calls + (calls == 1 ? " call" : " calls") + " (" + cachedHits + " cached); "
                + n.format(inputTokens) + " input / " + n.format(outputTokens) + " output tokens";
    }
}
