package net.zakkak.morning.ci;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.ConnectException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.langchain4j.exception.AuthenticationException;
import dev.langchain4j.exception.HttpException;
import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.service.Result;
import net.zakkak.morning.cache.CacheStore;
import net.zakkak.morning.config.CiStatusSection;
import net.zakkak.morning.github.actions.Job;
import net.zakkak.morning.llm.CandidateIssue;
import net.zakkak.morning.llm.CiRootCauseInput;
import net.zakkak.morning.llm.CiRootCauseVerdict;
import net.zakkak.morning.llm.CiTools;
import net.zakkak.morning.llm.LlmError;
import net.zakkak.morning.llm.LlmErrors;
import net.zakkak.morning.llm.LlmUsage;
import net.zakkak.morning.llm.RootCauseAnalyst;

class RootCauseServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-16T08:00:00Z"), ZoneOffset.UTC);
    private static final CiStatusSection SECTION = new CiStatusSection("s", "graalvm/mandrel", null, null, null, null, null, null);

    @TempDir
    Path dir;

    /** A fake model: records inputs, answers with a fixed verdict, or throws. */
    static final class FakeAnalyst implements RootCauseAnalyst {
        final List<CiRootCauseInput> inputs = new ArrayList<>();
        String model = "fake-model";
        RuntimeException failure;
        String matched = null;

        @Override
        public Result<CiRootCauseVerdict> analyse(CiRootCauseInput input, CiTools tools) {
            inputs.add(input);
            if (failure != null) {
                throw failure;
            }
            return Result.<CiRootCauseVerdict> builder()
                    .content(new CiRootCauseVerdict(matched, "One. Two. Three. Four.", CiRootCauseVerdict.Confidence.HIGH))
                    .tokenUsage(new TokenUsage(100, 10)).build();
        }

        @Override
        public String model() {
            return model;
        }
    }

    private static JobFailure row(long id, String hash, Novelty n, String... known) {
        List<KnownIssue> issues = new ArrayList<>();
        for (String k : known) {
            String[] p = k.split("#");
            issues.add(new KnownIssue(new IssueRef(p[0], Integer.parseInt(p[1])), "u", "title", "ISSUE", "OPEN", null, List.of(),
                    List.of(), KnownIssueStatus.NEEDS_OWNER));
        }
        return new JobFailure(List.of(new Job(id, 1, "job " + id, "failure", "u")), "", "job " + id,
                Optional.of(new FailureSignature(hash, "excerpt " + hash, List.of())), n,
                List.of(new TrackedIssue(new IssueRef("graalvm/mandrel", 898), issues)), RootCause.NOT_ANALYSED);
    }

    private static CiStatusReport report(JobFailure... rows) {
        RunGroup g = new RunGroup("s", new GroupKey(1, "main"), "w", RunGrouperTest.run(1, 1, "main", "failure", "2026-11-16T00:00:00Z"),
                null, List.of(rows), 0, List.of());
        return new CiStatusReport("s", "graalvm/mandrel", CLOCK.instant(), CLOCK.instant(), CLOCK.instant(), List.of(g), List.of(),
                List.of(), LlmUsage.NONE, List.of(), 0, 0);
    }

    private RootCauseService service(FakeAnalyst a, int budget) {
        return new RootCauseService(a, null, new CacheStore(dir, false), CLOCK, budget, id -> true);
    }

    private static List<RootCause.State> states(RootCauseService.Outcome o) {
        return o.reports().get(0).groups().get(0).failed().stream().map(f -> f.rootCause().state()).toList();
    }

    @Test
    void oneCallPerSignatureThenCached() {
        FakeAnalyst a = new FakeAnalyst();
        CiStatusReport r = report(row(1, "aa", Novelty.SEEN_BEFORE), row(2, "aa", Novelty.NEW), row(3, "bb", Novelty.NEW));
        RootCauseService.Outcome o = service(a, 15).resolve(List.of(SECTION), List.of(r));
        assertEquals(2, a.inputs.size());
        assertEquals(List.of("job 1", "job 2"), a.inputs.stream().filter(i -> i.excerpt().contains("aa")).findFirst().orElseThrow().jobNames());
        assertEquals("One. Two. Three.", o.reports().get(0).groups().get(0).failed().get(0).rootCause().text());
        assertEquals(new LlmUsage(2, 0, 0, 200, 20, null), o.reports().get(0).llm());

        FakeAnalyst again = new FakeAnalyst();
        CiStatusReport later = report(row(1, "aa", Novelty.SEEN_BEFORE), row(3, "bb", Novelty.NEW, "quarkusio/quarkus#1"));
        RootCauseService.Outcome o2 = service(again, 15).resolve(List.of(SECTION), List.of(later));
        assertEquals(0, again.inputs.size(), "SC-001: new candidates do not invalidate the verdict");
        assertEquals(RootCause.Source.MATCHED_PREVIOUS, o2.reports().get(0).groups().get(0).failed().get(0).rootCause().source());
        assertEquals(RootCause.Source.CACHED, o2.reports().get(0).groups().get(0).failed().get(1).rootCause().source());
    }

    @Test
    void anotherModelOrPromptVersionMisses() {
        service(new FakeAnalyst(), 15).resolve(List.of(SECTION), List.of(report(row(1, "aa", Novelty.NEW))));
        FakeAnalyst other = new FakeAnalyst();
        other.model = "other-model";
        service(other, 15).resolve(List.of(SECTION), List.of(report(row(1, "aa", Novelty.NEW))));
        assertEquals(1, other.inputs.size());
    }

    @Test
    void budgetOrder() {
        FakeAnalyst a = new FakeAnalyst();
        CiStatusReport r = report(row(1, "seen", Novelty.SEEN_BEFORE), row(2, "diff", Novelty.SEEN_BEFORE_DIFFERENT),
                row(3, "new1", Novelty.NEW), row(4, "new2", Novelty.NEW));
        RootCauseService.Outcome o = service(a, 3).resolve(List.of(SECTION), List.of(r));
        assertEquals(List.of("excerpt new1", "excerpt new2", "excerpt diff"), a.inputs.stream().map(CiRootCauseInput::excerpt).toList());
        assertEquals(List.of(RootCause.State.NOT_ANALYSED_BUDGET, RootCause.State.ANALYSED, RootCause.State.ANALYSED,
                RootCause.State.ANALYSED), states(o));
        assertEquals(1, o.reports().get(0).llm().skippedBudget());
        assertTrue(o.reports().get(0).warnings().contains("1 failures not analysed (budget 3)"));
    }

    @Test
    void firstErrorStopsFurtherCalls() {
        FakeAnalyst a = new FakeAnalyst();
        a.failure = new RuntimeException(new AuthenticationException("bad key"));
        RootCauseService.Outcome o = service(a, 15).resolve(List.of(SECTION), List.of(report(row(1, "aa", Novelty.NEW), row(2, "bb", Novelty.NEW))));
        assertEquals(1, a.inputs.size());
        assertEquals(LlmError.Kind.KEY_REJECTED, o.error().orElseThrow().kind());
        assertEquals(List.of(RootCause.State.NOT_ANALYSED_LLM_ERROR, RootCause.State.NOT_ANALYSED_LLM_ERROR), states(o));
    }

    @Test
    void errorClassification() {
        assertEquals(LlmError.Kind.KEY_REJECTED, LlmErrors.classify(new AuthenticationException("x")).kind());
        assertEquals(new LlmError(LlmError.Kind.KEY_REJECTED, "HTTP 403"), LlmErrors.classify(new HttpException(403, "body")));
        assertEquals(new LlmError(LlmError.Kind.REQUEST_FAILED, "HTTP 500"),
                LlmErrors.classify(new RuntimeException(new HttpException(500, "secret body"))));
        LlmError unreachable = LlmErrors.classify(new RuntimeException(new ConnectException("Connection refused")));
        assertEquals(LlmError.Kind.UNREACHABLE, unreachable.kind());
        assertEquals("ConnectException: Connection refused", unreachable.detail());
        assertEquals(LlmError.Kind.UNREACHABLE, LlmErrors.classify(new dev.langchain4j.exception.TimeoutException("t")).kind());
        assertEquals(new LlmError(LlmError.Kind.REQUEST_FAILED, "IllegalStateException"),
                LlmErrors.classify(new IllegalStateException("cannot parse " + "sk-ant-" + "x".repeat(30))));
        assertEquals(LlmError.Kind.UNREACHABLE, LlmErrors.classify(new java.net.UnknownHostException("api.anthropic.com")).kind());
        assertTrue(LlmErrors.classify(new RuntimeException(new IOException("x"))).kind() == LlmError.Kind.REQUEST_FAILED);
    }

    @Test
    void matchedIssueMustBeACandidate() {
        List<String> warnings = new ArrayList<>();
        List<CandidateIssue> c = List.of(new CandidateIssue("quarkusio/quarkus#1", "t", "Needs owner"));
        assertEquals("quarkusio/quarkus#1", RootCauseService.validMatch("Quarkusio/Quarkus#1", c, warnings));
        assertNull(RootCauseService.validMatch("null", c, warnings));
        assertNull(RootCauseService.validMatch("evil/repo#2", c, warnings));
        assertEquals(List.of("the LLM matched evil/repo#2, which is not a candidate; ignored"), warnings);
    }

    @Test
    void threeSentencesAtMost() {
        assertEquals("A. B? C!", RootCauseService.threeSentences("A. B? C! D. E."));
        assertEquals("Only one", RootCauseService.threeSentences(" Only one "));
    }
}
