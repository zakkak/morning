package net.zakkak.morning.ci;

import java.util.List;
import java.util.Optional;

import net.zakkak.morning.github.actions.Job;

/**
 * One output row: a failed job, or matrix siblings with the same failure collapsed together.
 *
 * @param jobs           at least 1
 * @param prefix         the first {@code " / "} segment of the job name, delimiter included
 * @param signature      empty when the log is unavailable and nothing is cached
 * @param tracked        tracking issues (US2); empty for strategy none or when none is found
 */
public record JobFailure(List<Job> jobs, String prefix, String normalisedName, Optional<FailureSignature> signature,
        Novelty novelty, List<TrackedIssue> tracked, RootCause rootCause) {

    public JobFailure {
        if (jobs.isEmpty()) {
            throw new IllegalArgumentException("a failure has at least one job");
        }
        jobs = List.copyOf(jobs);
        tracked = List.copyOf(tracked);
    }

    public Job first() {
        return jobs.get(0);
    }

    public JobFailure withTracked(List<TrackedIssue> t) {
        return new JobFailure(jobs, prefix, normalisedName, signature, novelty, t, rootCause);
    }

    public JobFailure withRootCause(RootCause r) {
        return new JobFailure(jobs, prefix, normalisedName, signature, novelty, tracked, r);
    }
}
