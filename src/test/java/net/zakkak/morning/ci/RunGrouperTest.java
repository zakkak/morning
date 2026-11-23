package net.zakkak.morning.ci;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import net.zakkak.morning.config.CiStatusSection;
import net.zakkak.morning.github.actions.WorkflowRun;

class RunGrouperTest {

    private static final Instant SINCE = Instant.parse("2026-11-15T08:00:00Z");
    private static final String REPO = "graalvm/mandrel";

    static WorkflowRun run(long id, long wf, String name, String branch, String event, String conclusion, String created,
            String updated, String head) {
        return new WorkflowRun(id, id, wf, name, ".github/workflows/" + name.toLowerCase().replace(' ', '-') + ".yml", branch,
                event, "sha" + id, head, conclusion == null ? "in_progress" : "completed", conclusion, 1,
                Instant.parse(created), Instant.parse(updated), "https://github.com/" + REPO + "/actions/runs/" + id);
    }

    static WorkflowRun run(long id, long wf, String branch, String conclusion, String created) {
        return run(id, wf, "Nightly", branch, "schedule", conclusion, created, created, REPO);
    }

    private static CiStatusSection section(List<String> branches, List<String> workflows, List<String> events, Boolean forks) {
        return new CiStatusSection("s", REPO, branches, workflows, events, forks, null, null);
    }

    private static final List<WorkflowRun> RUNS = List.of(
            run(1001, 100, "default", "failure", "2026-11-16T00:15:00Z"),
            run(1000, 100, "Nightly", "default", "schedule", "failure", "2026-11-15T00:15:00Z", "2026-11-15T02:40:00Z", REPO),
            run(1002, 100, "Nightly", "default", "push", "skipped", "2026-11-16T05:00:00Z", "2026-11-16T05:00:00Z", REPO),
            run(1004, 100, "mandrel/25.0", "failure", "2026-11-16T01:00:00Z"),
            run(1003, 300, "Repo Sync", "default", "schedule", "success", "2026-11-16T03:00:00Z", "2026-11-16T03:05:00Z", REPO),
            run(1005, 400, "Bi-weekly", "default", "schedule", "cancelled", "2026-11-16T01:30:00Z", "2026-11-16T02:00:00Z", REPO),
            run(1006, 200, "Mandrel-Quarkus tests", "fork-branch", "pull_request", "failure", "2026-11-16T04:00:00Z", "2026-11-16T04:30:00Z", "zakkak/mandrel"),
            run(1007, 500, "Weekly", "default", "schedule", null, "2026-11-16T06:00:00Z", "2026-11-16T07:00:00Z", REPO),
            run(1008, 200, "Mandrel-Quarkus tests", "dependabot/x", "pull_request", "success", "2026-11-16T04:00:00Z", "2026-11-16T04:30:00Z", REPO),
            // same name as 200, different workflow
            run(1009, 201, "Mandrel-Quarkus tests", "dependabot/x", "pull_request", "failure", "2026-11-16T04:00:00Z", "2026-11-16T04:30:00Z", REPO));

    @Test
    void windowForksSkippedCancelledAndInProgress() {
        RunGrouper.Selection s = RunGrouper.select(RUNS, section(null, null, null, null), SINCE);
        assertEquals(1001, s.latest().get(new GroupKey(100, "default")).id(), "skipped push run 1002 is ignored; 1000 is before the window");
        assertEquals(1004, s.latest().get(new GroupKey(100, "mandrel/25.0")).id());
        assertEquals(1003, s.latest().get(new GroupKey(300, "default")).id());
        assertEquals(1005, s.cancelled().get(new GroupKey(400, "default")).id());
        assertFalse(s.latest().containsKey(new GroupKey(400, "default")));
        assertFalse(s.latest().containsKey(new GroupKey(200, "fork-branch")), "fork");
        assertFalse(s.latest().containsKey(new GroupKey(500, "default")), "in progress");
        assertTrue(s.latest().containsKey(new GroupKey(200, "dependabot/x")));
        assertTrue(s.latest().containsKey(new GroupKey(201, "dependabot/x")), "same name, other workflow ID: separate group");
    }

    @Test
    void forksWhenAsked() {
        assertTrue(RunGrouper.select(RUNS, section(null, null, null, true), SINCE).latest().containsKey(new GroupKey(200, "fork-branch")));
    }

    @Test
    void filters() {
        assertEquals(List.of(new GroupKey(100, "mandrel/25.0")),
                List.copyOf(RunGrouper.select(RUNS, section(List.of("mandrel/*"), null, null, null), SINCE).latest().keySet()));
        assertEquals(List.of(new GroupKey(300, "default")),
                List.copyOf(RunGrouper.select(RUNS, section(null, List.of(".github/workflows/repo-sync.yml"), null, null), SINCE).latest().keySet()));
        assertEquals(2, RunGrouper.select(RUNS, section(null, List.of("Night*"), List.of("schedule"), null), SINCE).latest().size());
        assertEquals(2, RunGrouper.select(RUNS, section(null, null, List.of("pull_*"), null), SINCE).latest().size());
    }

    @Test
    void latestRunCancelledFallsBackToTheRunBefore() {
        List<WorkflowRun> runs = List.of(run(2, 100, "default", "cancelled", "2026-11-16T02:00:00Z"),
                run(1, 100, "default", "failure", "2026-11-16T01:00:00Z"));
        assertEquals(1, RunGrouper.select(runs, section(null, null, null, null), SINCE).latest().get(new GroupKey(100, "default")).id());
    }

    private static Iterator<List<WorkflowRun>> pages(List<List<WorkflowRun>> pages, List<String> calls, String branch) {
        calls.add(branch);
        return new ArrayList<>(pages).iterator();
    }

    @Test
    void previousRunIsFoundAcrossPagesSkippingCancelledAndSkipped() {
        Map<GroupKey, WorkflowRun> latest = Map.of(new GroupKey(100, "default"), run(1001, 100, "default", "failure", "2026-11-16T00:15:00Z"),
                new GroupKey(300, "default"), run(1003, 300, "default", "failure", "2026-11-16T03:00:00Z"));
        List<List<WorkflowRun>> branchPages = List.of(
                List.of(run(1002, 100, "default", "skipped", "2026-11-16T05:00:00Z"), run(1003, 300, "default", "failure", "2026-11-16T03:00:00Z"),
                        run(1001, 100, "default", "failure", "2026-11-16T00:15:00Z"), run(990, 100, "default", "cancelled", "2026-11-15T12:00:00Z")),
                List.of(run(1000, 100, "default", "failure", "2026-11-15T00:15:00Z")),
                List.of(run(900, 300, "default", "success", "2026-11-01T00:00:00Z")));
        List<String> calls = new ArrayList<>();
        Map<GroupKey, WorkflowRun> prev = RunGrouper.previous(latest, b -> pages(branchPages, calls, b));
        assertEquals(1000, prev.get(new GroupKey(100, "default")).id());
        assertEquals(900, prev.get(new GroupKey(300, "default")).id(), "weeks-old previous run is still used");
        assertEquals(List.of("default"), calls, "one listing per branch");
    }

    @Test
    void noPreviousRun() {
        Map<GroupKey, WorkflowRun> latest = Map.of(new GroupKey(100, "mandrel/25.0"), run(1004, 100, "mandrel/25.0", "failure", "2026-11-16T01:00:00Z"));
        assertTrue(RunGrouper.previous(latest, b -> List.of(List.of(latest.values().iterator().next())).iterator()).isEmpty());
    }

    @Test
    void stopsAfterFivePages() {
        Map<GroupKey, WorkflowRun> latest = Map.of(new GroupKey(100, "default"), run(1001, 100, "default", "failure", "2026-11-16T00:15:00Z"));
        int[] served = { 0 };
        Iterator<List<WorkflowRun>> endless = new Iterator<>() {
            public boolean hasNext() {
                return true;
            }

            public List<WorkflowRun> next() {
                served[0]++;
                return List.of(run(5000 + served[0], 999, "default", "success", "2026-11-10T00:00:00Z"));
            }
        };
        assertTrue(RunGrouper.previous(latest, b -> endless).isEmpty());
        assertEquals(RunGrouper.MAX_PAGES, served[0]);
    }
}
