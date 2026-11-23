package net.zakkak.morning.ci;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.zakkak.morning.cache.CacheStore;
import net.zakkak.morning.cache.CacheStore.Kind;
import net.zakkak.morning.cache.Entries.ExcerptEntry;
import net.zakkak.morning.cache.Entries.SignatureEntry;
import net.zakkak.morning.github.actions.Job;

class NoveltyTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-16T08:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path dir;

    private static final net.zakkak.morning.github.actions.WorkflowRun LATEST = RunGrouperTest.run(1001, 100, "default", "failure", "2026-11-16T00:15:00Z");
    private static final net.zakkak.morning.github.actions.WorkflowRun PREVIOUS = RunGrouperTest.run(1000, 100, "default", "failure", "2026-11-15T00:15:00Z");

    @Test
    void names() {
        assertEquals("Q IT Main", FailureAnalyser.normalisedName("Q IT  Main (ubuntu, 21)"));
        assertEquals("Q main G 25 latest / ", FailureAnalyser.prefix("Q main G 25 latest / Q IT Main"));
        assertEquals("Q main G 25 latest / ", FailureAnalyser.prefix("Q main G 25 latest / Resolve / Resolve Version"));
        assertEquals("Q main M 25.0 windows / ", FailureAnalyser.prefix("Q main M 25.0 windows / Q IT Main"));
        assertEquals("Build", FailureAnalyser.prefix("Build"));
    }

    @Test
    void noveltyRules() {
        Map<String, Optional<String>> before = Map.of("a", Optional.of("h1"), "b", Optional.empty());
        assertEquals(Novelty.NEW, FailureAnalyser.novelty("c", Optional.of("h1"), before));
        assertEquals(Novelty.SEEN_BEFORE, FailureAnalyser.novelty("a", Optional.of("h1"), before));
        assertEquals(Novelty.SEEN_BEFORE_DIFFERENT, FailureAnalyser.novelty("a", Optional.of("h2"), before));
        assertEquals(Novelty.SEEN_BEFORE, FailureAnalyser.novelty("b", Optional.of("h2"), before), "unknown previous signature");
    }

    @Test
    void fixtureScenario() {
        FakeActions actions = new FakeActions();
        CacheStore cache = new CacheStore(dir, false);
        RunGroup g = new FailureAnalyser(actions, cache, CLOCK).analyse("Mandrel CI", new GroupKey(100, "default"), LATEST, PREVIOUS);

        assertEquals(1, g.cancelledJobs(), "Q IT Extra is cancelled, not failed");
        List<String> rows = g.failed().stream()
                .map(f -> f.jobs().stream().map(Job::id).toList() + " " + f.novelty()).toList();
        assertEquals(List.of(
                "[10012] SEEN_BEFORE",
                "[10013] SEEN_BEFORE_DIFFERENT",
                "[10014] NEW",
                "[10018, 10019] NEW",
                "[10020] NEW"), rows);
        assertTrue(g.failed().get(4).signature().isEmpty(), "expired log: no signature");
        assertEquals(g.failed().get(0).signature().get().hash(), g.failed().get(3).signature().get().hash());

        // previous run: only same-name failures were downloaded (10002, 10003), not 10005 (Q IT Security)
        assertTrue(actions.downloads.containsAll(List.of(10002L, 10003L)));
        assertTrue(!actions.downloads.contains(10005L));
        assertTrue(cache.get(Kind.EXCERPTS, "10012", ExcerptEntry.class).isPresent());
        SignatureEntry sig = cache.get(Kind.SIGNATURES, g.failed().get(0).signature().get().hash(), SignatureEntry.class).orElseThrow();
        assertEquals(3, sig.seenIn().size(), "10012, 10018, 10019");
    }

    @Test
    void cachedExcerptsAvoidDownloads() {
        CacheStore cache = new CacheStore(dir, false);
        new FailureAnalyser(new FakeActions(), cache, CLOCK).analyse("s", new GroupKey(100, "default"), LATEST, PREVIOUS);
        FakeActions again = new FakeActions();
        new FailureAnalyser(again, cache, CLOCK).analyse("s", new GroupKey(100, "default"), LATEST, PREVIOUS);
        assertEquals(List.of(10020L), again.downloads, "only the expired log is tried again");
    }

    @Test
    void cachedExcerptIsUsedWhenTheLogHasExpired() {
        CacheStore cache = new CacheStore(dir, false);
        cache.put(Kind.EXCERPTS, "10020", new ExcerptEntry(10020, "Q main G 25 latest / Native build cleanup", 1001,
                "[ERROR] Tests run: 1, Failures: 1\n", List.of("[ERROR] Tests run: 1, Failures: 1"), "cafe", CLOCK.instant()));
        RunGroup g = new FailureAnalyser(new FakeActions(), cache, CLOCK).analyse("s", new GroupKey(100, "default"), LATEST, PREVIOUS);
        assertEquals("cafe", g.failed().get(4).signature().orElseThrow().hash());
    }

    @Test
    void noPreviousRunMeansNew() {
        RunGroup g = new FailureAnalyser(new FakeActions(), new CacheStore(dir, false), CLOCK).analyse("s",
                new GroupKey(100, "mandrel/25.0"), RunGrouperTest.run(1004, 100, "mandrel/25.0", "failure", "2026-11-16T01:00:00Z"), null);
        assertEquals(1, g.failed().size());
        assertEquals(Novelty.NEW, g.failed().get(0).novelty());
    }
}
