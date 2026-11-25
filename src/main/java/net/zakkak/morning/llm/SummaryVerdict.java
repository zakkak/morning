package net.zakkak.morning.llm;

import java.util.List;

import dev.langchain4j.model.output.structured.Description;

/** The structured output of the summary call (specs/004-daily-summary/contracts/llm.md). */
public record SummaryVerdict(
        @Description("The input items in the order to work on them today, most important first; each id at most once") List<SummaryVerdictItem> items) {
}
