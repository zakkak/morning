package net.zakkak.morning.llm;

import dev.langchain4j.service.Result;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * The root-cause call (contracts/llm.md): one independent, single-purpose call with structured
 * output. Built per analysis by {@link LangChainRootCauseAnalyst}, so each call gets its own tools.
 */
public interface CiRootCauseAnalyst {

    @SystemMessage(fromResource = "prompts/ci-root-cause-system.txt")
    Result<CiRootCauseVerdict> analyse(@UserMessage String input);
}
