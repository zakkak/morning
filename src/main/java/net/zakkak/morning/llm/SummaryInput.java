package net.zakkak.morning.llm;

import java.util.List;

/** The input of the summary call (004 research R5). Titles and reasons are redacted and untrusted. */
public record SummaryInput(List<SummaryInputItem> items) {
}
