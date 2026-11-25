package net.zakkak.morning.llm;

/** LLM use of one section (constitution Principle IV). */
public record LlmUsage(int calls, int cachedHits, int skippedBudget, long inputTokens, long outputTokens, LlmError error) {

    public static final LlmUsage NONE = new LlmUsage(0, 0, 0, 0, 0, null);
}
