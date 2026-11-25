package net.zakkak.morning.ci;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import net.zakkak.morning.cache.CacheStore;
import net.zakkak.morning.cache.StateStore;
import net.zakkak.morning.config.CiStatusSection;
import net.zakkak.morning.github.GraphQLQueries;
import net.zakkak.morning.github.actions.ActionsFetcher;
import net.zakkak.morning.github.actions.Job;
import net.zakkak.morning.github.actions.JobLog;
import net.zakkak.morning.github.actions.WorkflowRun;
import net.zakkak.morning.llm.LlmUsage;

/**
 * The deterministic part of one {@code ci-status} section: window → runs → groups → failures
 * (US1). Tracking issues (US2) and root causes (US3) are added to the report afterwards.
 */
public final class CiStatusRunner {

    static final Duration DEFAULT_WINDOW = Duration.ofHours(24);
    /** Runs created up to this long before the window may still finish inside it (research R2). */
    static final Duration CREATED_SLACK = Duration.ofHours(24);

    private final ActionsFetcher fetcher;
    private final GraphQLQueries github;
    private final CacheStore cache;
    private final StateStore state;
    private final Clock clock;

    public CiStatusRunner(ActionsFetcher fetcher, GraphQLQueries github, CacheStore cache, StateStore state, Clock clock) {
        this.fetcher = fetcher;
        this.github = github;
        this.cache = cache;
        this.state = state;
        this.clock = clock;
    }

    /** {@code --since}, else the section's last successful run, else 24h ago. */
    public static Instant windowStart(Optional<Instant> since, Optional<Instant> lastSuccess, Instant now) {
        return since.or(() -> lastSuccess).orElse(now.minus(DEFAULT_WINDOW));
    }

    public CiStatusReport run(CiStatusSection section, Optional<Instant> since) {
        int requestsBefore = fetcher.requests();
        Instant now = clock.instant();
        Instant from = windowStart(since, state.lastSuccess(section.name()), now);
        List<WorkflowRun> runs = fetcher.runsSince(section.repo(), from.minus(CREATED_SLACK), !section.workflows().isEmpty());
        RunGrouper.Selection selection = RunGrouper.select(runs, section, from);

        List<GroupSummary> green = new ArrayList<>();
        List<GroupSummary> cancelled = new ArrayList<>();
        Map<GroupKey, WorkflowRun> failing = new java.util.LinkedHashMap<>();
        selection.latest().forEach((key, run) -> {
            if ("success".equals(run.conclusion())) {
                green.add(summary(run, 0));
            } else {
                failing.put(key, run);
            }
        });
        Map<GroupKey, WorkflowRun> previous = RunGrouper.previous(failing,
                branch -> fetcher.completedRunPages(section.repo(), branch, !section.workflows().isEmpty()));

        CiActions ciActions = new CiActions() {
            @Override
            public List<Job> jobs(long runId) {
                return fetcher.jobs(runId);
            }

            @Override
            public JobLog log(long jobId) {
                return fetcher.log(jobId);
            }
        };
        FailureAnalyser analyser = new FailureAnalyser(ciActions, cache, clock);
        List<RunGroup> groups = new ArrayList<>();
        failing.forEach((key, run) -> {
            RunGroup g = analyser.analyse(section.name(), key, run, previous.get(key));
            if (!g.failed().isEmpty()) {
                groups.add(g);
            } else if (g.cancelledJobs() > 0) {
                cancelled.add(summary(run, g.cancelledJobs()));
            } else {
                green.add(summary(run, 0));
            }
        });
        selection.cancelled().values().forEach(r -> cancelled.add(summary(r, 0)));

        // US2: tracking issues and their known issues
        int graphqlBefore = github.requests();
        TrackingResolver tracking = new TrackingResolver(ciActions, cache, clock);
        List<RunGroup> tracked = groups.stream().map(g -> tracking.resolve(section, g)).toList();
        KnownIssues.Result known = new KnownIssues(new KnownIssueFetcher(github)).attach(tracked);
        return new CiStatusReport(section.name(), section.repo(), from, now, now, known.groups(), green, cancelled,
                LlmUsage.NONE, known.warnings(), fetcher.requests() - requestsBefore, github.requests() - graphqlBefore);
    }

    private static GroupSummary summary(WorkflowRun run, int cancelledJobs) {
        return new GroupSummary(run.workflowName(), run.branch(), run.url(), cancelledJobs);
    }
}
