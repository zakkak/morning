package net.zakkak.morning.ci;

/** A (workflow, branch) group. Workflows are identified by ID: names are not unique (research R1). */
public record GroupKey(long workflowId, String branch) {
}
