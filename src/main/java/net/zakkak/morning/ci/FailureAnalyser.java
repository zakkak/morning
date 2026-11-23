package net.zakkak.morning.ci;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.regex.Pattern;

import net.zakkak.morning.cache.CacheStore;
import net.zakkak.morning.cache.CacheStore.Kind;
import net.zakkak.morning.cache.Entries.ExcerptEntry;
import net.zakkak.morning.cache.Entries.Sighting;
import net.zakkak.morning.cache.Entries.SignatureEntry;
import net.zakkak.morning.github.GitHubException;
import net.zakkak.morning.github.actions.Job;
import net.zakkak.morning.github.actions.JobLog;
import net.zakkak.morning.github.actions.WorkflowRun;

/**
 * Turns a failing group's latest run into rows (research R3, R5): failed jobs, excerpts and
 * signatures, novelty against the previous run, and collapsed matrix siblings.
 */
public final class FailureAnalyser {

    static final Set<String> FAILED = Set.of("failure", "timed_out");
    static final int CONCURRENT_DOWNLOADS = 4;
    private static final Pattern MATRIX_SUFFIX = Pattern.compile("\\s*\\([^()]*\\)\\s*$");

    private final CiActions actions;
    private final CacheStore cache;
    private final Clock clock;

    public FailureAnalyser(CiActions actions, CacheStore cache, Clock clock) {
        this.actions = actions;
        this.cache = cache;
        this.clock = clock;
    }

    /** {@code name (a, b)} → {@code name}, whitespace collapsed. */
    static String normalisedName(String name) {
        return MATRIX_SUFFIX.matcher(name).replaceFirst("").replaceAll("\\s+", " ").strip();
    }

    /** The updater's prefix: the first {@code " / "} segment, delimiter included. */
    public static String prefix(String name) {
        return name.split("(?<=( / ))")[0];
    }

    /** FR-002b. {@code previous} maps normalised names to the previous run's failed jobs' hashes. */
    static Novelty novelty(String normalisedName, Optional<String> hash, Map<String, Optional<String>> previous) {
        if (!previous.containsKey(normalisedName)) {
            return Novelty.NEW;
        }
        Optional<String> before = previous.get(normalisedName);
        if (hash.isEmpty() || before.isEmpty() || hash.equals(before)) {
            return Novelty.SEEN_BEFORE;
        }
        return Novelty.SEEN_BEFORE_DIFFERENT;
    }

    /** One row per (prefix, signature, novelty); jobs without a signature are never collapsed. */
    static List<JobFailure> collapse(List<JobFailure> single) {
        Map<String, List<JobFailure>> byKey = new LinkedHashMap<>();
        for (JobFailure f : single) {
            String key = f.signature().isEmpty() ? "job:" + f.first().id()
                    : f.prefix() + "\u0000" + f.signature().get().hash() + "\u0000" + f.novelty();
            byKey.computeIfAbsent(key, k -> new ArrayList<>()).add(f);
        }
        List<JobFailure> out = new ArrayList<>();
        for (List<JobFailure> same : byKey.values()) {
            JobFailure first = same.get(0);
            List<Job> jobs = same.stream().flatMap(f -> f.jobs().stream()).toList();
            out.add(new JobFailure(jobs, first.prefix(), first.normalisedName(), first.signature(), first.novelty(),
                    first.tracked(), first.rootCause()));
        }
        return out;
    }

    /** The result for one group whose latest run did not succeed; empty {@code failed} means green or cancelled-only. */
    public RunGroup analyse(String section, GroupKey key, WorkflowRun latest, WorkflowRun previous) {
        List<Job> jobs = actions.jobs(latest.id());
        List<Job> failed = jobs.stream().filter(j -> FAILED.contains(j.conclusion())).toList();
        int cancelled = (int) jobs.stream().filter(j -> "cancelled".equals(j.conclusion())).count();
        if (failed.isEmpty()) {
            return new RunGroup(section, key, latest.workflowName(), latest, previous, List.of(), cancelled, jobs);
        }
        Map<Long, Optional<FailureSignature>> signatures = signatures(failed);

        Map<String, Optional<String>> before = new LinkedHashMap<>();
        if (previous != null) {
            Set<String> names = new java.util.HashSet<>(failed.stream().map(j -> normalisedName(j.name())).toList());
            List<Job> prevFailed = actions.jobs(previous.id()).stream()
                    .filter(j -> FAILED.contains(j.conclusion()) && names.contains(normalisedName(j.name()))).toList();
            Map<Long, Optional<FailureSignature>> prevSignatures = signatures(prevFailed);
            for (Job j : prevFailed) {
                before.put(normalisedName(j.name()), prevSignatures.get(j.id()).map(FailureSignature::hash));
            }
        }

        List<JobFailure> rows = new ArrayList<>();
        for (Job j : failed) {
            Optional<FailureSignature> sig = signatures.get(j.id());
            String name = normalisedName(j.name());
            rows.add(new JobFailure(List.of(j), prefix(j.name()), name, sig, novelty(name, sig.map(FailureSignature::hash), before),
                    List.of(), sig.isPresent() ? RootCause.NOT_ANALYSED : RootCause.of(RootCause.State.LOG_UNAVAILABLE)));
            sig.ifPresent(s -> recordSighting(s, section, latest.id(), j.name()));
        }
        return new RunGroup(section, key, latest.workflowName(), latest, previous, collapse(rows), cancelled, jobs);
    }

    /** Excerpts from the cache, else downloaded (at most 4 at a time), excerpted and cached. */
    Map<Long, Optional<FailureSignature>> signatures(Collection<Job> jobs) {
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
        JobLog log = actions.log(j.id());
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

    private void recordSighting(FailureSignature s, String section, long runId, String jobName) {
        Sighting sighting = new Sighting(section, runId, jobName, LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC));
        SignatureEntry entry = cache.get(Kind.SIGNATURES, s.hash(), SignatureEntry.class)
                .orElse(new SignatureEntry(s.hash(), s.excerpt(), List.of(), null));
        if (entry.seenIn().stream().anyMatch(x -> Objects.equals(x.section(), section) && x.runId() == runId
                && Objects.equals(x.jobName(), jobName))) {
            return;
        }
        List<Sighting> seen = new ArrayList<>(entry.seenIn());
        seen.add(sighting);
        cache.put(Kind.SIGNATURES, s.hash(), new SignatureEntry(s.hash(), entry.excerpt(), seen, entry.matchedIssue()));
    }
}
