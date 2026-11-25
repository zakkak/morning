package net.zakkak.morning.llm;

import dev.langchain4j.service.Result;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * The review-hint call (contracts/llm.md): one independent call, no tools, structured output.
 * Built per call by {@link LangChainReviewHintAnalyst}.
 */
public interface ReviewHinter {

    @SystemMessage(fromResource = "prompts/review-hint-system.txt")
    Result<ReviewHint> hint(@UserMessage String input);
}
