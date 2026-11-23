package net.zakkak.morning.github.actions;

import java.time.Instant;

/**
 * A completed or in-progress workflow run (data-model.md). {@code workflowPath} is null unless
 * the caller asked for paths (only needed by the {@code workflows} filter).
 */
public record WorkflowRun(long id, long number, long workflowId, String workflowName, String workflowPath,
        String branch, String event, String headSha, String headRepo, String status, String conclusion, int attempt,
        Instant createdAt, Instant updatedAt, String url) {

    public boolean completed() {
        return "completed".equals(status);
    }
}
