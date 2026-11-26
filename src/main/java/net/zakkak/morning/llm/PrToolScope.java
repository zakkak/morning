package net.zakkak.morning.llm;

import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * What one relatedness analysis's tool may touch (constitution Principle II; 001 contracts/llm.md):
 * the PR under analysis, only its listed files, one call, and the run-wide tool budget.
 */
public final class PrToolScope {

    public static final int CALLS_PER_ANALYSIS = 1;

    private final String repo;
    private final int number;
    private final Set<String> paths;
    private final AtomicInteger remaining = new AtomicInteger(CALLS_PER_ANALYSIS);
    private final AtomicInteger runRemaining;

    /** @param runRemaining shared by every analysis of the run */
    public PrToolScope(String repo, int number, Set<String> paths, AtomicInteger runRemaining) {
        this.repo = repo;
        this.number = number;
        this.paths = Set.copyOf(paths);
        this.runRemaining = runRemaining;
    }

    public String repo() {
        return repo;
    }

    public int number() {
        return number;
    }

    public boolean pathAllowed(String path) {
        return path != null && paths.contains(path);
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
}
