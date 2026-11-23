package net.zakkak.morning.ci;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.zakkak.morning.cache.CacheStore;
import net.zakkak.morning.config.CiStatusSection;
import net.zakkak.morning.config.CiStatusSection.Strategy;
import net.zakkak.morning.config.CiStatusSection.Tracking;
import net.zakkak.morning.config.TrackedIssueKey;
import net.zakkak.morning.github.actions.Job;
import net.zakkak.morning.github.actions.JobLog;

class TrackingResolverTest {

    @TempDir
    Path dir;

    private static final String P = "Q main M 25.0 / ";
    private static final String INPUTS = "2026-11-16T00:35:01.7546104Z Inputs:\n"
            + "2026-11-16T00:35:01.6957044Z \u001B[36;1m  \"issue-number\": \"898\",\u001B[0m\n"
            + "2026-11-16T00:35:01.7681492Z   issue-number: 898\n"
            + "2026-11-16T00:35:01.7681492Z   issue-repo: graalvm/mandrel\n"
            + "2026-11-16T00:35:01.7682063Z   mandrel-it-issue-number: 366\n";

    private final Map<Long, String> logs = new HashMap<>();

    private TrackingResolver resolver() {
        return new TrackingResolver(new CiActions() {
            public List<Job> jobs(long runId) {
                return List.of();
            }

            public JobLog log(long jobId) {
                String l = logs.get(jobId);
                return l == null ? JobLog.expired(jobId) : new JobLog(jobId, Optional.of(l), JobLog.LogStatus.OK);
            }
        }, new CacheStore(dir, false), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
    }

    private static final CiStatusSection SECTION = new CiStatusSection("s", "graalvm/mandrel", null, null, null, null,
            new Tracking(Strategy.WORKFLOW_INPUTS, "Resolve Version and Generate Matrix", List.of(
                    new TrackedIssueKey("issue-number", null, "issue-repo", List.of("Q IT", "Mandrel build", "Keep graal/master in sync")),
                    new TrackedIssueKey("mandrel-it-issue-number", "Karm/mandrel-integration-tests", null, List.of("Q Mandrel IT")))),
            null);

    private static JobFailure failure(Job j) {
        return new JobFailure(List.of(j), FailureAnalyser.prefix(j.name()), j.name(), Optional.empty(), Novelty.NEW, List.of(),
                RootCause.NOT_ANALYSED);
    }

    private List<String> issues(List<Job> runJobs, Job failed) {
        return resolver().issues(SECTION, runJobs, failure(failed)).stream().map(IssueRef::toString).toList();
    }

    @Test
    void fromTheInputsJobUnderTheSamePrefix() {
        Job inputs = new Job(1, 9, P + "Resolve Quarkus version / Resolve Version and Generate Matrix", "success", "u");
        Job otherInputs = new Job(2, 9, "Q main M 25.0 windows / Resolve Version and Generate Matrix", "success", "u");
        Job qit = new Job(3, 9, P + "Q IT Main", "failure", "u");
        Job it = new Job(4, 9, P + "Q Mandrel IT", "failure", "u");
        logs.put(1L, INPUTS);
        logs.put(2L, INPUTS.replace("898", "111"));
        List<Job> run = List.of(otherInputs, inputs, qit, it);
        assertEquals(List.of("graalvm/mandrel#898"), issues(run, qit), "the windows prefix is a different configuration");
        assertEquals(List.of("Karm/mandrel-integration-tests#366"), issues(run, it));
    }

    @Test
    void fromTheJobsOwnLogWithoutAnInputsJob() {
        Job sync = new Job(5, 9, "Keep graal/master in sync", "failure", "u");
        logs.put(5L, "2026-11-16T00:00:00.0Z issue-number: 741\n");
        assertEquals(List.of("graalvm/mandrel#741"), issues(List.of(sync), sync), "no issue-repo: the section's repo");
    }

    @Test
    void noMatchingEntryOrNoKeys() {
        Job other = new Job(6, 9, P + "Native build cleanup", "failure", "u");
        logs.put(6L, INPUTS);
        assertEquals(List.of(), issues(List.of(other), other), "matches no jobs pattern");
        Job qit = new Job(7, 9, P + "Q IT Main", "failure", "u");
        logs.put(7L, "nothing here\n");
        assertEquals(List.of(), issues(List.of(qit), qit), "keys in neither log");
    }

    @Test
    void keyBoundaries() {
        assertEquals(Map.of("mandrel-it-issue-number", "366"),
                TrackingResolver.parse("  mandrel-it-issue-number: 366\n", Set.of("issue-number", "mandrel-it-issue-number")));
        assertEquals(Map.of(), TrackingResolver.parse("\"issue-number\": \"898\",\n", Set.of("issue-number")));
    }

    @Test
    void strategyNoneLeavesRowsAlone() {
        CiStatusSection none = new CiStatusSection("s", "a/b", null, null, null, null, null, null);
        Job j = new Job(8, 9, "x", "failure", "u");
        RunGroup g = new RunGroup("s", new GroupKey(1, "main"), "w", RunGrouperTest.run(9, 1, "main", "failure", "2026-11-16T00:00:00Z"),
                null, List.of(failure(j)), 0, List.of(j));
        assertEquals(List.of(), resolver().resolve(none, g).failed().get(0).tracked());
    }
}
