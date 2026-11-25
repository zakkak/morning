package net.zakkak.morning.llm;

import dev.langchain4j.model.output.structured.Description;

/** The structured output of the review-hint call (specs/003-review-candidates/contracts/llm.md). */
public record ReviewHint(
        @Description("One short clause, at most 120 characters, that the facts do not already say; empty if there is nothing to add") String note,
        @Description("LOW, MEDIUM or HIGH, reflecting how strongly the input supports the note") CiRootCauseVerdict.Confidence confidence) {
}
