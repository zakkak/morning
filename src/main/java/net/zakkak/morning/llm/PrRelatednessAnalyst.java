package net.zakkak.morning.llm;

import dev.langchain4j.service.Result;

/** One relatedness verdict with the given tool; implemented over LangChain4j, faked in tests. */
public interface PrRelatednessAnalyst {

    /** Bump when the prompts or the input shape change: it is part of the verdict cache key. */
    String PROMPT_VERSION = "pr-relatedness/1";

    Result<PrRelatednessVerdict> analyse(PrRelatednessInput input, PrTools tools);

    /** The model name, part of the verdict cache key. */
    String model();
}
