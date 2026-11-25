package net.zakkak.morning.llm;

/** One to-do as the summary call sees it (FR-003): ids, titles, states and a one-line reason only. */
public record SummaryInputItem(String id, String category, String ref, String title, String state, String reason) {
}
