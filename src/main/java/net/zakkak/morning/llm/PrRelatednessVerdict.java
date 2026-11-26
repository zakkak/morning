package net.zakkak.morning.llm;

import dev.langchain4j.model.output.structured.Description;

/**
 * The structured output of the relatedness call (001 contracts/llm.md). All strings, read
 * leniently and normalised in code (003 research R11): an enum makes the whole answer unreadable
 * when a small model writes "Not related" or "N/A".
 */
public record PrRelatednessVerdict(
        @Description("related, not related, or unsure") String related,
        @Description("low, medium or high, reflecting how strongly the evidence supports the answer") String confidence,
        @Description("At most 2 sentences that cite the evidence: a file, a test or an error") String reason) {
}
