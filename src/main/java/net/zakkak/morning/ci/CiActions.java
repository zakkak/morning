package net.zakkak.morning.ci;

import java.util.List;

import net.zakkak.morning.github.actions.Job;
import net.zakkak.morning.github.actions.JobLog;

/** What the analysis needs from Actions; implemented over {@code ActionsFetcher} (and fakes in tests). */
public interface CiActions {
    List<Job> jobs(long runId);

    JobLog log(long jobId);
}
