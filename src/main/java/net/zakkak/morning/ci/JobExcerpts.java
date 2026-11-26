package net.zakkak.morning.ci;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.function.LongFunction;

import net.zakkak.morning.cache.CacheStore;
import net.zakkak.morning.cache.CacheStore.Kind;
import net.zakkak.morning.cache.Entries.ExcerptEntry;
import net.zakkak.morning.github.GitHubException;
import net.zakkak.morning.github.actions.Job;
import net.zakkak.morning.github.actions.JobLog;

/**
 * A failed job's excerpt and signature (002 research R5), from the cache ({@code excerpts/{jobId}.json})
 * or downloaded, excerpted and cached. Shared by the CI status analysis and the my-prs relatedness
 * verdicts (001 research R13). An expired or empty log gives {@code Optional.empty()}.
 */
public final class JobExcerpts {

    static final int CONCURRENT_DOWNLOADS = 4;

    private final LongFunction<JobLog> logs;
    private final CacheStore cache;
    private final Clock clock;

    public JobExcerpts(LongFunction<JobLog> logs, CacheStore cache, Clock clock) {
        this.logs = logs;
        this.cache = cache;
        this.clock = clock;
    }

    /** Excerpts from the cache, else downloaded (at most 4 at a time), excerpted and cached. */
    public Map<Long, Optional<FailureSignature>> signatures(Collection<Job> jobs) {
        Map<Long, Optional<FailureSignature>> out = new ConcurrentHashMap<>();
        List<Job> missing = new ArrayList<>();
        for (Job j : jobs) {
            Optional<ExcerptEntry> cached = cache.get(Kind.EXCERPTS, String.valueOf(j.id()), ExcerptEntry.class);
            if (cached.isPresent()) {
                out.put(j.id(), Optional.of(toSignature(cached.get())));
            } else {
                missing.add(j);
            }
        }
        if (missing.isEmpty()) {
            return out;
        }
        Semaphore permits = new Semaphore(CONCURRENT_DOWNLOADS);
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (Job j : missing) {
                futures.add(pool.submit(() -> {
                    permits.acquireUninterruptibly();
                    try {
                        out.put(j.id(), download(j));
                    } finally {
                        permits.release();
                    }
                }));
            }
            for (Future<?> f : futures) {
                f.get();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GitHubException("interrupted while downloading logs", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException r) {
                throw r;
            }
            throw new GitHubException("cannot download logs: " + e.getCause(), e.getCause());
        }
        return out;
    }

    private Optional<FailureSignature> download(Job j) {
        JobLog log = logs.apply(j.id());
        if (log.status() != JobLog.LogStatus.OK || log.text().isEmpty()) {
            return Optional.empty();
        }
        LogExcerpter.Excerpt e = LogExcerpter.excerpt(log.text().get());
        SignatureNormaliser.Signature s = SignatureNormaliser.of(e.matchedLines());
        ExcerptEntry entry = new ExcerptEntry(j.id(), j.name(), j.runId(), e.text(), s.lines(), s.hash(), clock.instant());
        cache.put(Kind.EXCERPTS, String.valueOf(j.id()), entry);
        return Optional.of(toSignature(entry));
    }

    private static FailureSignature toSignature(ExcerptEntry e) {
        return new FailureSignature(e.signatureHash(), e.excerpt(), e.signatureLines() == null ? List.of() : e.signatureLines());
    }
}
