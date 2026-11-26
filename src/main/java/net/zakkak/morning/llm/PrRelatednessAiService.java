package net.zakkak.morning.llm;

import dev.langchain4j.service.Result;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * The relatedness call (001 contracts/llm.md): one independent, single-purpose call with structured
 * output. Built per analysis by {@link LangChainPrRelatednessAnalyst}, so each call gets its own tool.
 */
public interface PrRelatednessAiService {

    @SystemMessage(fromResource = "prompts/pr-relatedness-system.txt")
    Result<PrRelatednessVerdict> analyse(@UserMessage String input);
}
