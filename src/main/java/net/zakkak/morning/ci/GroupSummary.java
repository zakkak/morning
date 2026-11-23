package net.zakkak.morning.ci;

/**
 * A footer entry: a green group, or a cancelled one.
 *
 * @param cancelledJobs jobs cancelled in the latest run; 0 when the whole run was cancelled
 */
public record GroupSummary(String workflowName, String branch, String runUrl, int cancelledJobs) {
}
