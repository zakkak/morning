package net.zakkak.morning.summary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;

import net.zakkak.morning.cache.ResultStore;
import net.zakkak.morning.config.CiStatusSection;
import net.zakkak.morning.config.MyPrsSection;
import net.zakkak.morning.config.ReviewCandidatesSection;
import net.zakkak.morning.config.Section;
import net.zakkak.morning.config.SummarySection;
import net.zakkak.morning.config.SummarySection.Category;

/** Research R3, on fixtures/summary (its README lists the expected items). */
class SummaryBuilderTest {

    static final Instant NOW = Instant.parse("2026-11-25T08:05:00Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    static final MyPrsSection PRS = new MyPrsSection("My PRs", null, null);
    static final CiStatusSection CI = new CiStatusSection("Mandrel CI", "graalvm/mandrel", null, null, null, null, null, null);
    static final ReviewCandidatesSection REVIEWS = new ReviewCandidatesSection("Quarkus native-image reviews",
            "quarkusio/quarkus", List.of("area/native-image"), null, null, null, null, null, null);
    static final SummarySection SUMMARY = new SummarySection(null, null);

    @TempDir
    Path dir;
    ResultStore store;

    /** Saves the three fixture documents, as the commands would. */
    static void seed(ResultStore store, Instant ci, Instant prs, Instant reviews) throws Exception {
        ObjectMapper json = new ObjectMapper();
        Path f = Path.of("src/test/resources/fixtures/summary");
        store.save(PRS.name(), PRS.type(), json.readTree(Files.readString(f.resolve("my-prs.json"))), prs);
        store.save(CI.name(), CI.type(), json.readTree(Files.readString(f.resolve("ci-status.json"))), ci);
        store.save(REVIEWS.name(), REVIEWS.type(), json.readTree(Files.readString(f.resolve("reviews.json"))), reviews);
    }

    @BeforeEach
    void setUp() throws Exception {
        store = new ResultStore(dir);
        seed(store, Instant.parse("2026-11-25T08:03:00Z"), Instant.parse("2026-11-25T08:02:00Z"),
                Instant.parse("2026-11-25T07:40:00Z"));
    }

    private SummaryReport build(SummarySection summary) {
        List<Section> configured = List.of(PRS, CI, REVIEWS, summary);
        return SummaryBuilder.build(summary, configured, store, CLOCK);
    }

    private static List<String> rows(SummaryReport r) {
        return r.items().stream().map(i -> i.id() + " " + i.category() + " " + i.ref() + " | " + i.reason()).toList();
    }

    @Test
    void defaultOrder() {
        SummaryReport r = build(SUMMARY);
        assertEquals(List.of(
                "i1 CHANGES_REQUESTED quarkusio/quarkus#58610 | changes requested",
                "i2 MY_CI_FAILURES oracle/graal#14954 | failing: lint, unit",
                "i3 NEW_CI_FAILURES Nightly / default | Nightly / default: Q IT Native (+1) (new)",
                "i4 NEW_CI_FAILURES Nightly / default | Nightly / default: Q IT Main (different failure)",
                "i5 NEEDS_OWNER oracle/graal#12345 | needs an owner; tracked for Q IT Main",
                "i6 REVIEWS quarkusio/quarkus#58515 | review requested from you, CI green, no other reviews",
                "i7 REVIEWS quarkusio/quarkus#58426 | CI green, no other reviews",
                "i8 REVIEWS quarkusio/quarkus#56399 | CI green, no other reviews",
                "i9 REVIEWS quarkusio/quarkus#58752 | CI green, no other reviews",
                "i10 REVIEWS quarkusio/quarkus#58131 | CI green, no other reviews"), rows(r));
        assertEquals(Map.of("Quarkus native-image reviews", 2), r.moreReviews());
        assertEquals("score 8.3", r.items().get(5).state());
        assertEquals("https://github.com/graalvm/mandrel/actions/runs/1/job/12", r.items().get(2).url());
        assertEquals("Watchdog fires in the heap dump test", r.items().get(4).title());
    }

    @Test
    void omittedCategoriesFollowInDefaultOrder() {
        SummaryReport r = build(new SummarySection(null, List.of(Category.REVIEWS, Category.NEEDS_OWNER)));
        assertEquals(List.of(Category.REVIEWS, Category.NEEDS_OWNER, Category.CHANGES_REQUESTED, Category.MY_CI_FAILURES,
                Category.NEW_CI_FAILURES), r.items().stream().map(Item::category).distinct().toList());
        assertEquals("i1", r.items().get(0).id());
        assertEquals("quarkusio/quarkus#58515", r.items().get(0).ref());
    }

    @Test
    void sources() {
        store.fail(CI.name(), CI.type(), "GitHub request failed: Code=502", NOW);
        ReviewCandidatesSection never = new ReviewCandidatesSection("Never run", "a/b", List.of("x"), null, null, null, null,
                null, null);
        SummaryReport r = SummaryBuilder.build(SUMMARY, List.of(PRS, CI, never, SUMMARY), store, CLOCK);
        assertEquals(List.of("My PRs", "Mandrel CI", "Never run"), r.sources().stream().map(Source::section).toList());
        assertEquals(Instant.parse("2026-11-25T08:03:00Z"), r.sources().get(1).savedAt(), "the last good result");
        assertEquals("GitHub request failed: Code=502", r.sources().get(1).lastError().message());
        assertNull(r.sources().get(2).savedAt());
        assertEquals(5, r.items().size(), "CI items still come from the last good result");
    }

    @Test
    void checkNames() {
        assertEquals("none", SummaryBuilder.names(List.of()));
        assertEquals("a, b, c (+2)", SummaryBuilder.names(List.of("a", "b", "c", "d", "e")));
    }

    /** 001 US2: a HIGH "not related" verdict is not listed as my failure; MEDIUM is. */
    @Test
    void verdictsCount() throws Exception {
        ObjectMapper json = new ObjectMapper();
        assertTrue(SummaryBuilder.unrelated(json.readTree("""
                {"class": "NOT_ANALYSED", "verdict": {"state": "ANALYSED", "related": "NOT_RELATED", "confidence": "HIGH"}}""")));
        assertFalse(SummaryBuilder.unrelated(json.readTree("""
                {"class": "NOT_ANALYSED", "verdict": {"state": "ANALYSED", "related": "NOT_RELATED", "confidence": "MEDIUM"}}""")));
        assertFalse(SummaryBuilder.unrelated(json.readTree("{\"class\": \"NOT_ANALYSED\"}")), "documents saved before US2");
        assertTrue(SummaryBuilder.unrelated(json.readTree("{\"class\": \"UNRELATED_FAILS_ON_BASE\"}")));
    }
}
