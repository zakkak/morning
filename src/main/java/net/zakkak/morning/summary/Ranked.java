package net.zakkak.morning.summary;

/** An item in the LLM's order, with its one-line reason (research R5), labelled as LLM output. */
public record Ranked(Item item, String why) {
}
