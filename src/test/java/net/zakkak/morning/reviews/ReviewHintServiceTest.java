package net.zakkak.morning.reviews;

import static net.zakkak.morning.reviews.ReviewFixtures.NOW;
import static net.zakkak.morning.reviews.ReviewFixtures.pr;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.langchain4j.exception.HttpException;
import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.service.Result;
import dev.langchain4j.service.output.OutputParsingException;
import net.zakkak.morning.cache.CacheStore;
import net.zakkak.morning.config.ReviewCandidatesSection;
import net.zakkak.morning.llm.LlmError;
import net.zakkak.morning.llm.ReviewHint;
import net.zakkak.morning.llm.ReviewHintAnalyst;
import net.zakkak.morning.llm.ReviewHintInput;
import net.zakkak.morning.prs.Mergeable;
import net.zakkak.morning.prs.ReviewDecision;

/** Spec 003 US2, research R7. */
class ReviewHintServiceTest {

    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final String TOKEN = "ghp_" + "a".repeat(36);

    @TempDir
    Path dir;

    static final class FakeAnalyst implements ReviewHintAnalyst {
        final List<ReviewHintInput> inputs = new ArrayList<>();
        String model = "fake-fast";
        String note = "Check the substitution.";
        RuntimeException failure;
        String confidence = "MEDIUM";
        boolean unreadable;

        @Override
        public Result<ReviewHint> hint(ReviewHintInput input) {
            inputs.add(input);
            if (failure != null) {
                throw failure;
            }
            if (unreadable) {
                throw new OutputParsingException("Failed to parse \"Nothing to add.\" into ReviewHint", null);
            }
            return Result.<ReviewHint> builder().content(new ReviewHint(note, confidence))
                    .tokenUsage(new TokenUsage(100, 10)).build();
        }

        @Override
        public String model() {
            return model;
        }
    }

    private static ReviewCandidatesSection section(int explainTop) {
        return new ReviewCandidatesSection("s", "quarkusio/quarkus", List.of("area/mandrel"), List.of("**/graal/**"),
                List.of(), null, null, explainTop, null);
    }

    private static Candidate candidate(int n, String head, String body, List<String> paths) {
        return candidate(n, head, body, paths, List.of(), List.of());
    }

    private static Candidate candidate(int n, String head, String body, List<String> paths, List<Activity> activity,
            List<String> failing) {
        PrDetails d = new PrDetails("PR_" + n, Mergeable.MERGEABLE, ReviewDecision.REVIEW_REQUIRED, head, null, List.of(), NOW,
                NOW, activity, body, failing);
        return new Candidate(pr(n, "Title " + n, List.of(), paths), d, List.of(new Reason(Reason.Kind.PATH, "**/graal/**")),
                paths, false, CiState.NONE, 0, List.of("no CI", "no other reviews"), 1.0, List.of(), null);
    }

    private static ReviewCandidatesReport report(Candidate... cs) {
        return new ReviewCandidatesReport("s", "quarkusio/quarkus", "zakkak", NOW, 10, List.of(cs), List.of(), null, 3, List.of());
    }

    private ReviewHintService service(FakeAnalyst a, int budget, Optional<LlmError> prior) {
        return new ReviewHintService(a, new CacheStore(dir, false), CLOCK, budget, prior);
    }

    private static List<Hint> hints(ReviewHintService.Outcome o) {
        return o.reports().get(0).candidates().stream().map(Candidate::hint).toList();
    }

    @Test
    void onlyTheTopRowsGetACall() {
        FakeAnalyst a = new FakeAnalyst();
        ReviewHintService.Outcome o = service(a, 15, Optional.empty()).explain(List.of(section(2)),
                List.of(report(candidate(1, "h1", "b", List.of()), candidate(2, "h2", "b", List.of()),
                        candidate(3, "h3", "b", List.of()))));
        assertEquals(2, a.inputs.size());
        List<Hint> h = hints(o);
        assertEquals(new Hint(Hint.State.ANALYSED, "Check the substitution.", "MEDIUM"), h.get(0));
        assertEquals(Hint.State.ANALYSED, h.get(1).state());
        assertNull(h.get(2));
        assertEquals(2, o.reports().get(0).llm().calls());
        assertEquals(200, o.reports().get(0).llm().inputTokens());
        assertTrue(o.error().isEmpty());
    }

    @Test
    void secondRunIsCached() {
        FakeAnalyst a = new FakeAnalyst();
        ReviewCandidatesReport r = report(candidate(1, "h1", "b", List.of()));
        service(a, 15, Optional.empty()).explain(List.of(section(5)), List.of(r));
        ReviewHintService.Outcome second = service(a, 0, Optional.empty()).explain(List.of(section(5)), List.of(r));
        assertEquals(1, a.inputs.size());
        assertEquals(new Hint(Hint.State.CACHED, "Check the substitution.", "MEDIUM"), hints(second).get(0));
        assertEquals(1, second.reports().get(0).llm().cachedHits());
        assertEquals(0, second.reports().get(0).llm().calls());
    }

    @Test
    void cacheKeyFollowsTheInputs() {
        FakeAnalyst a = new FakeAnalyst();
        service(a, 15, Optional.empty()).explain(List.of(section(5)), List.of(report(candidate(1, "h1", "b", List.of()))));
        service(a, 15, Optional.empty()).explain(List.of(section(5)), List.of(report(candidate(1, "h2", "b", List.of()))));
        service(a, 15, Optional.empty()).explain(List.of(section(5)), List.of(report(candidate(1, "h2", "other", List.of()))));
        ReviewCandidatesSection other = new ReviewCandidatesSection("s", "quarkusio/quarkus", List.of("area/other"),
                List.of("**/graal/**"), List.of(), null, null, 5, null);
        service(a, 15, Optional.empty()).explain(List.of(other), List.of(report(candidate(1, "h2", "other", List.of()))));
        a.model = "another-model";
        service(a, 15, Optional.empty()).explain(List.of(other), List.of(report(candidate(1, "h2", "other", List.of()))));
        assertEquals(5, a.inputs.size());
    }

    @Test
    void overBudget() {
        FakeAnalyst a = new FakeAnalyst();
        ReviewHintService.Outcome o = service(a, 1, Optional.empty()).explain(List.of(section(5)),
                List.of(report(candidate(1, "h1", "b", List.of()), candidate(2, "h2", "b", List.of()))));
        assertEquals(List.of(Hint.State.ANALYSED, Hint.State.BUDGET), hints(o).stream().map(Hint::state).toList());
        assertEquals(1, o.reports().get(0).llm().skippedBudget());
    }

    @Test
    void firstErrorStopsTheCalls() {
        FakeAnalyst a = new FakeAnalyst();
        a.failure = new RuntimeException(new HttpException(500, "secret body"));
        ReviewHintService.Outcome o = service(a, 15, Optional.empty()).explain(List.of(section(5), section(5)),
                List.of(report(candidate(1, "h1", "b", List.of()), candidate(2, "h2", "b", List.of())),
                        report(candidate(3, "h3", "b", List.of()))));
        assertEquals(1, a.inputs.size());
        assertEquals(new LlmError(LlmError.Kind.REQUEST_FAILED, "HTTP 500"), o.error().orElseThrow());
        assertEquals(List.of(Hint.LLM_ERROR, Hint.LLM_ERROR), hints(o));
        assertEquals(Hint.LLM_ERROR, o.reports().get(1).candidates().get(0).hint());
        assertEquals("LLM request failed (HTTP 500); remaining hints not analysed.", o.error().get().message("hints"));
    }

    @Test
    void anEarlierErrorMeansNoCall() {
        FakeAnalyst a = new FakeAnalyst();
        ReviewHintService.Outcome o = service(a, 15, Optional.of(new LlmError(LlmError.Kind.KEY_REJECTED, "HTTP 401")))
                .explain(List.of(section(5)), List.of(report(candidate(1, "h1", "b", List.of()))));
        assertEquals(0, a.inputs.size());
        assertEquals(List.of(Hint.LLM_ERROR), hints(o));
        assertTrue(o.error().isEmpty(), "already reported by the root causes");
    }

    @Test
    void inputIsRedactedAndCapped() {
        FakeAnalyst a = new FakeAnalyst();
        String body = "token " + TOKEN + " " + "x".repeat(5000);
        List<String> paths = IntStream.range(0, 40).mapToObj(i -> "a/graal/F" + i + ".java").toList();
        service(a, 15, Optional.empty()).explain(List.of(section(5)), List.of(report(candidate(1, "h1", body, paths))));
        ReviewHintInput in = a.inputs.get(0);
        assertFalse(in.bodyExcerpt().contains(TOKEN));
        assertEquals(ReviewHintService.BODY_CHARS, in.bodyExcerpt().length());
        assertEquals(30, in.matchingPaths().size());
        assertEquals(List.of("no CI", "no other reviews"), in.facts());
        assertEquals("zakkak", in.reviewer());
        assertEquals(List.of("area/mandrel"), in.interests().labels());
    }

    @Test
    void commentsAndChecksAreRedactedAndCapped() {
        FakeAnalyst a = new FakeAnalyst();
        List<Activity> activity = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            activity.add(new Activity("u" + i, Activity.Kind.COMMENT, NOW.minusSeconds(1000 - i), "comment " + i + " " + TOKEN
                    + " " + "y".repeat(1000)));
        }
        activity.add(new Activity("r", Activity.Kind.REVIEW, NOW, null));
        List<String> failing = IntStream.range(0, 25).mapToObj(i -> "check " + i).toList();
        service(a, 15, Optional.empty()).explain(List.of(section(5)),
                List.of(report(candidate(1, "h1", "b", List.of(), activity, failing))));
        ReviewHintInput in = a.inputs.get(0);
        assertEquals(8, in.comments().size());
        assertEquals("u4", in.comments().get(0).author(), "the last 8, oldest first");
        assertTrue(in.comments().stream().allMatch(c -> c.text().length() <= 400 && !c.text().contains(TOKEN)));
        assertEquals(20, in.failingChecks().size());
    }

    @Test
    void confidenceIsReadLeniently() {
        assertEquals("MEDIUM", ReviewHintService.confidence(" medium "));
        assertEquals("HIGH", ReviewHintService.confidence("High"));
        assertEquals("LOW", ReviewHintService.confidence(""));
        assertEquals("LOW", ReviewHintService.confidence("N/A"));
        assertEquals("LOW", ReviewHintService.confidence(null));
        FakeAnalyst a = new FakeAnalyst();
        a.confidence = "medium";
        ReviewHintService.Outcome o = service(a, 15, Optional.empty()).explain(List.of(section(5)),
                List.of(report(candidate(1, "h1", "b", List.of()))));
        assertEquals(new Hint(Hint.State.ANALYSED, "Check the substitution.", "MEDIUM"), hints(o).get(0));
    }

    @Test
    void anUnreadableAnswerSkipsOnlyThatRow() {
        FakeAnalyst a = new FakeAnalyst();
        a.unreadable = true;
        ReviewHintService.Outcome o = service(a, 15, Optional.empty()).explain(List.of(section(5)),
                List.of(report(candidate(1, "h1", "b", List.of()), candidate(2, "h2", "b", List.of()))));
        assertEquals(2, a.inputs.size(), "the next row is still analysed");
        assertEquals(List.of(Hint.UNREADABLE, Hint.UNREADABLE), hints(o));
        assertTrue(o.error().isEmpty(), "not an LLM error");
        assertEquals(List.of("the LLM's answer for #1 could not be read; not analysed",
                "the LLM's answer for #2 could not be read; not analysed"), o.reports().get(0).warnings());
        assertNull(o.reports().get(0).llm().error());
    }

    @Test
    void noteIsOneShortLine() {
        assertEquals("first", ReviewHintService.oneLine("\n  first  \nsecond"));
        assertEquals("y".repeat(119) + "…", ReviewHintService.oneLine("y".repeat(300)));
        String two = "First sentence fits. " + "Second one is far too long to fit ".repeat(4);
        assertEquals("First sentence fits.", ReviewHintService.oneLine(two));
        assertEquals("alpha ".repeat(20).strip() + "…", ReviewHintService.oneLine("alpha ".repeat(30)));
        assertEquals("v1.2 is fine.", ReviewHintService.oneLine("v1.2 is fine. " + "x".repeat(200)));
        assertEquals("", ReviewHintService.oneLine(null));
    }
}
