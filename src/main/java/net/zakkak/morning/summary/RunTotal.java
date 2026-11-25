package net.zakkak.morning.summary;

/** FR-004: the LLM use of the whole run. */
public record RunTotal(int calls, int cachedHits, long inputTokens, long outputTokens) {

    public static final RunTotal NONE = new RunTotal(0, 0, 0, 0);
}
