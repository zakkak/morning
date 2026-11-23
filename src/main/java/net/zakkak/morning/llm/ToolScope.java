package net.zakkak.morning.llm;

import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongPredicate;

/**
 * What one analysis's tools may touch (constitution Principle II): the section's repositories,
 * the jobs fetched in this run, at most 5 tool calls, and a run-wide tool budget shared by all
 * analyses.
 */
public final class ToolScope {

    public static final int CALLS_PER_ANALYSIS = 5;

    private final Set<String> allowedRepos;
    private final LongPredicate jobs;
    private final AtomicInteger remaining = new AtomicInteger(CALLS_PER_ANALYSIS);
    private final AtomicInteger runRemaining;

    /** @param runRemaining shared by every analysis of the run: 5 × the run's LLM call budget */
    public ToolScope(Set<String> allowedRepos, LongPredicate jobs, AtomicInteger runRemaining) {
        this.allowedRepos = allowedRepos.stream().map(r -> r.toLowerCase(Locale.ROOT)).collect(java.util.stream.Collectors.toSet());
        this.jobs = jobs;
        this.runRemaining = runRemaining;
    }

    public boolean repoAllowed(String repo) {
        return repo != null && allowedRepos.contains(repo.toLowerCase(Locale.ROOT));
    }

    public boolean jobAllowed(long jobId) {
        return jobs.test(jobId);
    }

    /** Takes one call from both budgets; false when either is spent. */
    public boolean take() {
        if (remaining.getAndDecrement() <= 0) {
            remaining.incrementAndGet();
            return false;
        }
        if (runRemaining.getAndDecrement() <= 0) {
            runRemaining.incrementAndGet();
            return false;
        }
        return true;
    }

    public int remaining() {
        return remaining.get();
    }
}
