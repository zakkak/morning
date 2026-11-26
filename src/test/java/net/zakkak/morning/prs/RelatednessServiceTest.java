package net.zakkak.morning.prs;

import static net.zakkak.morning.prs.Fixtures.pr;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.service.Result;
import dev.langchain4j.service.output.OutputParsingException;
import net.zakkak.morning.cache.CacheStore;
import net.zakkak.morning.github.actions.JobLog;
import net.zakkak.morning.llm.ChangedFile;
import net.zakkak.morning.llm.LlmError;
import net.zakkak.morning.llm.PrRelatednessAnalyst;
import net.zakkak.morning.llm.PrRelatednessInput;
import net.zakkak.morning.llm.PrRelatednessVerdict;
import net.zakkak.morning.llm.PrTools;
import net.zakkak.morning.prs.Relatedness.State;

/** FR-006, US2 scenarios 1–2, research R13–R17. */
class RelatednessServiceTest {

    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-26T08:00:00Z"), ZoneOffset.UTC);
    static final String TOKEN = "ghp_" + "a".repeat(36);
    static final String LOG_A = "Error: Could not resolve dependency org.example:lib\n";
    static final String LOG_B = "[ERROR] Tests run: 3, Failures: 1\n[ERROR]   FooTest.bar:42 expected 1\n";

    @TempDir
    Path dir;

    static final class FakeAnalyst implements PrRelatednessAnalyst {
        final List<PrRelatednessInput> inputs = new ArrayList<>();
        final Deque<Object> answers = new ArrayDeque<>();

        @Override
        public Result<PrRelatednessVerdict> analyse(PrRelatednessInput input, PrTools tools) {
            inputs.add(input);
            Object a = answers.isEmpty() ? new PrRelatednessVerdict("not related", "high", "Network. Not the change. Extra.")
                    : answers.poll();
            if (a instanceof RuntimeException e) {
                throw e;
            }
            return Result.<PrRelatednessVerdict> builder().content((PrRelatednessVerdict) a).tokenUsage(new TokenUsage(100, 10))
                    .build();
        }

        @Override
        public String model() {
            return "fake-model";
        }
    }

    static final class FakeGitHub implements RelatednessGitHub {
        final Map<Long, String> logs = new HashMap<>();
        final List<Long> downloaded = new ArrayList<>();
        final List<List<String>> contexts = new ArrayList<>();
        Map<String, String> texts = Map.of();
        int requests;

        @Override
        public synchronized JobLog log(String repo, long jobId) {
            requests += 2;
            downloaded.add(jobId);
            String text = logs.get(jobId);
            return text == null ? JobLog.expired(jobId) : new JobLog(jobId, Optional.of(text), JobLog.LogStatus.OK);
        }

        @Override
        public synchronized RelatednessContext context(List<String> prIds, List<String> checkIds) {
            requests++;
            contexts.add(prIds);
            Map<String, List<ChangedFile>> files = new HashMap<>();
            Map<String, Integer> counts = new HashMap<>();
            prIds.forEach(id -> {
                files.put(id, List.of(new ChangedFile("src/Foo.java", 3, 1)));
                counts.put(id, 1);
            });
            return new RelatednessContext(files, counts, texts);
        }

        @Override
        public synchronized int requests() {
            return requests;
        }
    }

    static CheckContext job(String name, long id) {
        return new CheckContext(name, CheckContext.Kind.CHECK_RUN, Outcome.FAILURE,
                "https://github.com/example-org/alpha/actions/runs/9/job/" + id, "github-actions", Fixtures.AT, id, "CR_" + id, null);
    }

    static MyPrsReport report(List<CheckFailure>... perPr) {
        List<PullRequestStatus> statuses = new ArrayList<>();
        for (int i = 0; i < perPr.length; i++) {
            statuses.add(PrSorter.analyse(pr(i + 1, "2026-11-0" + (i + 1) + "T00:00:00Z", null, Mergeable.MERGEABLE, false),
                    perPr[i]));
        }
        return new MyPrsReport("my-prs", CLOCK.instant(), PrSorter.sort(statuses), 1, List.of());
    }

    static CheckFailure unclassified(CheckContext c) {
        return new CheckFailure(c, FailureClass.NOT_ANALYSED, null);
    }

    RelatednessService service(FakeAnalyst a, FakeGitHub g, int budget, Optional<LlmError> prior) {
        return new RelatednessService(a, null, g, new CacheStore(dir, false), CLOCK, budget, new AtomicInteger(100), prior);
    }

    @Test
    void oneCallPerSignatureThenCached() {
        FakeGitHub g = new FakeGitHub();
        g.logs.put(1L, LOG_A + TOKEN);
        g.logs.put(2L, LOG_A + TOKEN);
        g.logs.put(3L, LOG_B);
        FakeAnalyst a = new FakeAnalyst();
        MyPrsReport r = report(List.of(unclassified(job("a (1)", 1)), unclassified(job("a (2)", 2)), unclassified(job("b", 3)),
                new CheckFailure(job("base", 4), FailureClass.UNRELATED_FAILS_ON_BASE, "failed on base")));

        RelatednessService.Outcome o = service(a, g, 30, Optional.empty()).resolve(r);

        assertEquals(2, o.calls(), "jobs 1 and 2 share a signature");
        assertEquals(List.of("a (1)", "a (2)"), a.inputs.get(0).checks());
        assertFalse(a.inputs.toString().contains(TOKEN), "redacted");
        assertEquals(List.of(1L, 2L, 3L), g.downloaded.stream().sorted().toList(), "the rule-classified check is never fetched");
        List<CheckFailure> f = o.report().prs().get(0).failures();
        assertEquals("not related (high)", f.get(0).verdict().label());
        assertEquals("Network. Not the change.", f.get(0).verdict().reason());
        assertEquals(f.get(0).signature().hash(), f.get(1).signature().hash());
        assertEquals(State.NOT_ANALYSED, f.get(3).verdict().state());
        assertEquals(PrGroup.OTHER, o.report().prs().get(0).group(), "all unrelated now");
        assertEquals(2, o.report().llm().calls());
        assertEquals(1 + 6 + 1, o.report().apiRequests(), "3 jobs and one files request");

        FakeGitHub again = new FakeGitHub();
        FakeAnalyst a2 = new FakeAnalyst();
        RelatednessService.Outcome o2 = service(a2, again, 30, Optional.empty()).resolve(r);
        assertEquals(0, o2.calls());
        assertTrue(a2.inputs.isEmpty());
        assertEquals(0, again.requests, "excerpts and verdicts cached: no GitHub request");
        assertEquals(2, o2.report().llm().cachedHits());
        assertEquals(Relatedness.Source.CACHED, o2.report().prs().get(0).failures().get(0).verdict().source());
    }

    @Test
    void budgetExpiredLogAndUnreadableAnswer() {
        FakeGitHub g = new FakeGitHub();
        g.logs.put(1L, LOG_A);
        g.logs.put(2L, LOG_B);
        g.logs.put(3L, "Error: three\n");
        FakeAnalyst a = new FakeAnalyst();
        a.answers.add(new OutputParsingException("Failed to parse \"x\"", null));
        MyPrsReport r = report(List.of(unclassified(job("one", 1)), unclassified(job("two", 2)), unclassified(job("three", 3)),
                unclassified(job("gone", 5))));

        RelatednessService.Outcome o = service(a, g, 2, Optional.empty()).resolve(r);

        List<CheckFailure> f = o.report().prs().get(0).failures();
        assertEquals(State.NOT_ANALYSED_UNREADABLE, f.get(0).verdict().state());
        assertEquals(State.ANALYSED, f.get(1).verdict().state(), "the next signature is still analysed");
        assertEquals(State.NOT_ANALYSED_BUDGET, f.get(2).verdict().state());
        assertEquals(State.NOT_ANALYSED_NO_LOG, f.get(3).verdict().state());
        assertTrue(o.error().isEmpty());
        assertEquals(List.of("1 failure not analysed (budget 2)"), o.report().warnings());
        assertEquals(PrGroup.CI_FAILURE, o.report().prs().get(0).group());
    }

    @Test
    void providerErrorStopsTheRest() {
        FakeGitHub g = new FakeGitHub();
        g.logs.put(1L, LOG_A);
        g.logs.put(2L, LOG_B);
        FakeAnalyst a = new FakeAnalyst();
        a.answers.add(new RuntimeException("boom"));
        MyPrsReport r = report(List.of(unclassified(job("one", 1))), List.of(unclassified(job("two", 2))));

        RelatednessService.Outcome o = service(a, g, 30, Optional.empty()).resolve(r);

        assertEquals(1, a.inputs.size());
        assertTrue(o.error().isPresent());
        assertTrue(o.report().prs().stream().flatMap(s -> s.failures().stream())
                .allMatch(f -> f.verdict().state() == State.NOT_ANALYSED_LLM_ERROR));
        assertEquals(o.error().get(), o.report().llm().error());
    }

    @Test
    void priorErrorMeansNoCall() {
        FakeGitHub g = new FakeGitHub();
        g.logs.put(1L, LOG_A);
        FakeAnalyst a = new FakeAnalyst();
        RelatednessService.Outcome o = service(a, g, 30, Optional.of(new LlmError(LlmError.Kind.KEY_REJECTED, "HTTP 401")))
                .resolve(report(List.of(unclassified(job("one", 1)))));
        assertTrue(a.inputs.isEmpty());
        assertTrue(o.error().isEmpty(), "reported by whoever hit it");
        assertEquals(State.NOT_ANALYSED_LLM_ERROR, o.report().prs().get(0).failures().get(0).verdict().state());
    }

    @Test
    void nonActionsChecksUseTheirText() {
        FakeGitHub g = new FakeGitHub();
        g.texts = Map.of("CR_EXT", "Build failed\nmodule core: compilation error");
        FakeAnalyst a = new FakeAnalyst();
        CheckContext ext = new CheckContext("ext-ci", CheckContext.Kind.CHECK_RUN, Outcome.FAILURE, null, "other-ci", Fixtures.AT,
                77L, "CR_EXT", null);
        CheckContext status = new CheckContext("jenkins", CheckContext.Kind.STATUS_CONTEXT, Outcome.FAILURE, null, null, Fixtures.AT,
                null, null, "Build #12 failed");
        CheckContext empty = new CheckContext("silent", CheckContext.Kind.STATUS_CONTEXT, Outcome.FAILURE, null, null, Fixtures.AT,
                null, null, "");
        RelatednessService.Outcome o = service(a, g, 30, Optional.empty())
                .resolve(report(List.of(unclassified(ext), unclassified(status), unclassified(empty))));
        assertEquals(2, a.inputs.size());
        assertTrue(a.inputs.get(0).excerpt().contains("compilation error"));
        assertEquals(List.of(List.of("PR_1")), g.contexts, "one request for texts and files");
        assertTrue(g.downloaded.isEmpty());
        assertEquals(State.NOT_ANALYSED_NO_LOG, o.report().prs().get(0).failures().get(2).verdict().state());
        assertEquals(List.of(new ChangedFile("src/Foo.java", 3, 1)), a.inputs.get(0).changedFiles());
    }

    @Test
    void nothingToJudge() {
        FakeGitHub g = new FakeGitHub();
        MyPrsReport r = report(List.of(new CheckFailure(job("x", 1), FailureClass.LIKELY_FLAKY, null)));
        RelatednessService.Outcome o = service(new FakeAnalyst(), g, 30, Optional.empty()).resolve(r);
        assertEquals(r, o.report());
        assertNull(o.report().llm());
        assertEquals(0, g.requests);
    }

    @Test
    void runIdFromTheUrl() {
        assertEquals(45697449073L, RelatednessService.runId("https://github.com/K/m/actions/runs/45697449073/job/139498438891"));
        assertEquals(0, RelatednessService.runId(null));
    }
}
