package net.zakkak.morning.llm;

/** One recent PR comment, as given to the hint call: redacted, at most 400 characters. */
public record HintComment(String author, String date, String text) {
}
