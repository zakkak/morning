package net.zakkak.morning.ci;

import java.util.List;
import java.util.function.UnaryOperator;

import net.zakkak.morning.github.actions.WorkflowRun;

/**
 * A failing (workflow, branch) group.
 *
 * @param previous the previous completed, non-cancelled, non-skipped run of the group, or null
 * @param failed   the rows, in job order
 */
public record RunGroup(String section, GroupKey key, String workflowName, WorkflowRun latest, WorkflowRun previous,
        List<JobFailure> failed, int cancelledJobs) {

    public RunGroup {
        failed = List.copyOf(failed);
    }

    public RunGroup mapFailures(UnaryOperator<JobFailure> f) {
        return new RunGroup(section, key, workflowName, latest, previous, failed.stream().map(f).toList(), cancelledJobs);
    }
}
