package net.zakkak.morning.llm;

import dev.langchain4j.service.Result;

/** One review hint; implemented over LangChain4j, faked in tests. */
public interface ReviewHintAnalyst {

    /** Bump when the prompts or the input shape change: it is part of the hint cache key. */
    String PROMPT_VERSION = "review-hint/1";

    Result<ReviewHint> hint(ReviewHintInput input);

    /** The model name, part of the hint cache key. */
    String model();
}
