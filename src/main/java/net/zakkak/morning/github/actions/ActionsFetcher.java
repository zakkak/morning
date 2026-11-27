package net.zakkak.morning.github.actions;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.kohsuke.github.GHException;
import org.kohsuke.github.GHFileNotFoundException;
import org.kohsuke.github.GHPullRequestFileDetail;
import org.kohsuke.github.GHRepository;
import org.kohsuke.github.GHWorkflowJob;
import org.kohsuke.github.GHWorkflowRun;
import org.kohsuke.github.GitHub;
import org.kohsuke.github.HttpException;
import org.kohsuke.github.PagedIterator;

import net.zakkak.morning.github.GitHubException;

/**
 * Actions runs, jobs and logs through hub4j (ADR-0004): the only class that calls hub4j, and only
 * through the allowlisted read methods (ArchUnit). hub4j objects never leave this package: callers
 * get records, and the hub4j objects needed for later calls are kept here by ID.
 */
public final class ActionsFetcher {

    static final int PAGE = 100;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ISO_LOCAL_DATE.withZone(ZoneOffset.UTC);

    private final GitHub github;
    private final CountingConnector connector;
    private final Map<String, GHRepository> repos = new HashMap<>();
    private final Map<Long, GHWorkflowRun> runs = new ConcurrentHashMap<>();
    private final Map<Long, GHWorkflowJob> jobs = new ConcurrentHashMap<>();
    private final Map<String, String> workflowPaths = new HashMap<>();
    /** Raw logs downloaded in this run, kept for the LLM's moreLog tool; never persisted (research R8). */
    private final Map<Long, String> logs = new ConcurrentHashMap<>();

    ActionsFetcher(GitHub github, CountingConnector connector) {
        this.github = github;
        this.connector = connector;
    }

    /** REST requests made so far, retries included. */
    public int requests() {
        return connector.requests();
    }

    /**
     * Every run of {@code repo} created on or after {@code createdFrom}'s day (UTC), all pages.
     *
     * @param withPaths also resolve each workflow's file path (one request per workflow)
     */
    public List<WorkflowRun> runsSince(String repo, Instant createdFrom, boolean withPaths) {
        return call("list workflow runs of " + repo, () -> {
            GHRepository r = repo(repo);
            List<WorkflowRun> out = new ArrayList<>();
            for (GHWorkflowRun run : r.queryWorkflowRuns().created(">=" + DAY.format(createdFrom)).list()
                    .withPageSize(PAGE)) {
                out.add(toRecord(repo, run, withPaths));
            }
            return out;
        });
    }

    /** Pages of completed runs on one branch, newest first, fetched lazily (research R2). */
    public Iterator<List<WorkflowRun>> completedRunPages(String repo, String branch, boolean withPaths) {
        PagedIterator<GHWorkflowRun> it = call("list runs of " + repo + " on " + branch,
                () -> repo(repo).queryWorkflowRuns().branch(branch).status(GHWorkflowRun.Status.COMPLETED).list()
                        .withPageSize(PAGE).iterator());
        return new Iterator<>() {
            @Override
            public boolean hasNext() {
                return call("list runs of " + repo + " on " + branch, it::hasNext);
            }

            @Override
            public List<WorkflowRun> next() {
                return call("list runs of " + repo + " on " + branch, () -> {
                    List<WorkflowRun> page = new ArrayList<>();
                    for (GHWorkflowRun run : it.nextPage()) {
                        page.add(toRecord(repo, run, withPaths));
                    }
                    return page;
                });
            }
        };
    }

    /** The jobs of a run's latest attempt, all pages. The run must have been listed before. */
    public List<Job> jobs(long runId) {
        GHWorkflowRun run = runs.get(runId);
        if (run == null) {
            throw new IllegalArgumentException("run " + runId + " was not listed in this run");
        }
        return call("list jobs of run " + runId, () -> {
            List<Job> out = new ArrayList<>();
            for (GHWorkflowJob job : run.listJobs().withPageSize(PAGE)) {
                jobs.put(job.getId(), job);
                out.add(new Job(job.getId(), runId, job.getName(), lower(job.getConclusion()),
                        String.valueOf(job.getHtmlUrl())));
            }
            return out;
        });
    }

    /**
     * One job of {@code repo} by ID, for a check run of my PR (001 research R13): its check run's
     * {@code databaseId} is the job ID. The job is registered, so {@link #knows} and {@link #log}
     * accept it. Empty when the job is gone (404).
     */
    public java.util.Optional<Job> job(String repo, long jobId) {
        GHWorkflowJob known = jobs.get(jobId);
        if (known != null) {
            return java.util.Optional.of(toRecord(known));
        }
        // an unreadable repository is an error, not a missing job
        GHRepository r = call("read " + repo, () -> repo(repo));
        try {
            GHWorkflowJob job = r.getWorkflowJob(jobId);
            jobs.put(jobId, job);
            return java.util.Optional.of(toRecord(job));
        } catch (GHFileNotFoundException e) {
            return java.util.Optional.empty();
        } catch (HttpException e) {
            if (e.getResponseCode() == 404) {
                return java.util.Optional.empty();
            }
            throw new GitHubException("cannot read job " + jobId + " of " + repo + ": HTTP " + e.getResponseCode(), e);
        } catch (IOException e) {
            throw new GitHubException("cannot read job " + jobId + " of " + repo + ": " + e.getMessage(), e);
        }
    }

    private static Job toRecord(GHWorkflowJob job) {
        return new Job(job.getId(), job.getRunId(), job.getName(), lower(job.getConclusion()), String.valueOf(job.getHtmlUrl()));
    }

    /**
     * The unified diff of one file of a pull request (ADR-0004: GraphQL has no patches), or empty
     * when the PR has no such file or GitHub shows no patch for it (binary, too large).
     */
    public java.util.Optional<String> prFilePatch(String repo, int number, String path) {
        return call("read the files of " + repo + "#" + number, () -> {
            for (GHPullRequestFileDetail f : repo(repo).getPullRequest(number).listFiles().withPageSize(PAGE)) {
                if (path.equals(f.getFilename())) {
                    return java.util.Optional.ofNullable(f.getPatch());
                }
            }
            return java.util.Optional.<String> empty();
        });
    }

    /** True if {@code jobId} was listed through {@link #jobs(long)} in this run. */
    public boolean knows(long jobId) {
        return jobs.containsKey(jobId);
    }

    /**
     * A job's log, downloaded once per run and then kept in memory. Expired logs (410, 404) are
     * reported, not thrown.
     */
    public JobLog log(long jobId) {
        GHWorkflowJob job = jobs.get(jobId);
        if (job == null) {
            throw new IllegalArgumentException("job " + jobId + " was not listed in this run");
        }
        String kept = logs.get(jobId);
        if (kept != null) {
            return new JobLog(jobId, java.util.Optional.of(kept), JobLog.LogStatus.OK);
        }
        try {
            String text = job.downloadLogs(ActionsFetcher::readUtf8);
            logs.put(jobId, text);
            return new JobLog(jobId, java.util.Optional.of(text), JobLog.LogStatus.OK);
        } catch (GHFileNotFoundException e) {
            return JobLog.expired(jobId);
        } catch (HttpException e) {
            if (e.getResponseCode() == 410 || e.getResponseCode() == 404) {
                return JobLog.expired(jobId);
            }
            throw new GitHubException("cannot download the log of job " + jobId + ": HTTP " + e.getResponseCode(), e);
        } catch (IOException e) {
            throw new GitHubException("cannot download the log of job " + jobId + ": " + e.getMessage(), e);
        }
    }

    private static String readUtf8(InputStream in) throws IOException {
        return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }

    /** Synchronized: the relatedness verdicts look jobs up from parallel log downloads (001 US2). */
    private synchronized GHRepository repo(String name) throws IOException {
        GHRepository r = repos.get(name);
        if (r == null) {
            r = github.getRepository(name);
            repos.put(name, r);
        }
        return r;
    }

    private WorkflowRun toRecord(String repo, GHWorkflowRun run, boolean withPaths) throws IOException {
        runs.put(run.getId(), run);
        GHRepository head = run.getHeadRepository();
        String path = null;
        if (withPaths) {
            String key = repo + ":" + run.getWorkflowId();
            path = workflowPaths.get(key);
            if (path == null) {
                path = repo(repo).getWorkflow(run.getWorkflowId()).getPath();
                workflowPaths.put(key, path);
            }
        }
        return new WorkflowRun(run.getId(), run.getRunNumber(), run.getWorkflowId(), run.getName(), path,
                run.getHeadBranch(), run.getEvent() == null ? null : lower(run.getEvent()), run.getHeadSha(),
                head == null ? null : head.getFullName(), lower(run.getStatus()), lower(run.getConclusion()),
                (int) run.getRunAttempt(), instant(run.getCreatedAt()), instant(run.getUpdatedAt()),
                String.valueOf(run.getHtmlUrl()));
    }

    private static String lower(Object e) {
        return e == null ? null : e.toString().toLowerCase(Locale.ROOT);
    }

    private static Instant instant(Date d) {
        return d == null ? null : d.toInstant();
    }

    @FunctionalInterface
    private interface IoCall<T> {
        T get() throws IOException;
    }

    private static <T> T call(String what, IoCall<T> c) {
        try {
            return c.get();
        } catch (GHFileNotFoundException e) {
            throw new GitHubException("cannot " + what + ": not found, or the token cannot read it", e);
        } catch (HttpException e) {
            throw new GitHubException("cannot " + what + ": " + status(e), e);
        } catch (IOException e) {
            throw new GitHubException("cannot " + what + ": " + e.getMessage(), e);
        } catch (GHException | UncheckedIOException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            if (cause instanceof HttpException h) {
                throw new GitHubException("cannot " + what + ": " + status(h), e);
            }
            throw new GitHubException("cannot " + what + ": " + cause.getMessage(), e);
        }
    }

    /**
     * The HTTP status, or, when hub4j read none (code -1: a reset connection, an empty response, a
     * TLS failure), the underlying cause: hub4j's own message then only repeats the -1.
     */
    private static String status(HttpException e) {
        if (e.getResponseCode() >= 0) {
            return "HTTP " + e.getResponseCode();
        }
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root == e ? e.getMessage() : root.getClass().getSimpleName() + ": " + root.getMessage();
    }
}
