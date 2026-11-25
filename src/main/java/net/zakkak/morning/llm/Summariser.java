package net.zakkak.morning.llm;

import dev.langchain4j.service.Result;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/** The summary call: one independent call, no tools, structured output. Built per call. */
public interface Summariser {

    @SystemMessage(fromResource = "prompts/summary-system.txt")
    Result<SummaryVerdict> rank(@UserMessage String input);
}
