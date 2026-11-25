package net.zakkak.morning.llm;

import dev.langchain4j.model.output.structured.Description;

/** The structured output of the review-hint call (specs/003-review-candidates/contracts/llm.md). */
public record ReviewHint(@Description("One line, at most 160 characters: what to look at first") String note) {
}
