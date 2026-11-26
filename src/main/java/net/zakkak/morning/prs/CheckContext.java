package net.zakkak.morning.prs;

import java.time.Instant;

/**
 * One check on a commit: a GitHub Actions/App check run or a commit status.
 *
 * @param url details URL, if any
 * @param app the GitHub App slug for check runs (e.g. {@code github-actions}), else null
 * @param at when the result was produced (check run completion, or status creation); null
 *        while pending
 * @param databaseId {@code CheckRun.databaseId}: for {@code github-actions} the job ID (research
 *        R13). The schema says {@code Int}, but GitHub sends 64-bit values. Null for statuses
 * @param nodeId {@code CheckRun.id}, for the text lookup of non-Actions check runs (R14)
 * @param description {@code StatusContext.description} (R14)
 */
public record CheckContext(String name, Kind kind, Outcome outcome, String url, String app, Instant at, Long databaseId,
        String nodeId, String description) {

    public enum Kind {
        CHECK_RUN, STATUS_CONTEXT
    }

    public CheckContext(String name, Kind kind, Outcome outcome, String url, String app, Instant at) {
        this(name, kind, outcome, url, app, at, null, null, null);
    }

    /** A GitHub Actions job whose log can be read by ID. */
    public boolean isActionsJob() {
        return kind == Kind.CHECK_RUN && "github-actions".equals(app) && databaseId != null;
    }
}
