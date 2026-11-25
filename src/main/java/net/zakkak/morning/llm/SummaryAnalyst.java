package net.zakkak.morning.llm;

import dev.langchain4j.service.Result;

/** The prioritised summary; implemented over LangChain4j, faked in tests. */
public interface SummaryAnalyst {

    /** Bump when the prompts or the input shape change: it is part of the cache key. */
    String PROMPT_VERSION = "summary/1";

    Result<SummaryVerdict> rank(SummaryInput input);

    String model();
}
