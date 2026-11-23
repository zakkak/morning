package net.zakkak.morning.llm;

import dev.langchain4j.service.Result;

/** One root-cause analysis with the given tools; implemented over LangChain4j, faked in tests. */
public interface RootCauseAnalyst {

    /** Bump when the prompts or the input shape change: it is part of the verdict cache key. */
    String PROMPT_VERSION = "ci-root-cause/1";

    Result<CiRootCauseVerdict> analyse(CiRootCauseInput input, CiTools tools);

    /** The model name, part of the verdict cache key. */
    String model();
}
