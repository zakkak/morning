package net.zakkak.morning.github.actions;

/** A job of a workflow run's latest attempt. {@code conclusion} is lower case, as in the REST API. */
public record Job(long id, long runId, String name, String conclusion, String url) {
}
