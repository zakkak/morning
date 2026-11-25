package net.zakkak.morning.llm;

import dev.langchain4j.model.output.structured.Description;

/** One ranked item: strings only (003 research R11). */
public record SummaryVerdictItem(
        @Description("The id of one input item, for example i3") String id,
        @Description("Why it is at this place, at most 120 characters, from the input only") String why) {
}
