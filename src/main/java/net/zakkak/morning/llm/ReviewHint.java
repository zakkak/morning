package net.zakkak.morning.llm;

import dev.langchain4j.model.output.structured.Description;

/** The structured output of the review-hint call (specs/003-review-candidates/contracts/llm.md). */
public record ReviewHint(@Description("One sentence, at most 160 characters: what the PR changes, and why, as its title and body state it") String note) {
}
