package net.zakkak.morning.summary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;

import dev.langchain4j.exception.HttpException;
import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.service.Result;
import dev.langchain4j.service.output.OutputParsingException;
import net.zakkak.morning.cache.CacheStore;
import net.zakkak.morning.config.SummarySection.Category;
import net.zakkak.morning.llm.LlmError;
import net.zakkak.morning.llm.SummaryAnalyst;
import net.zakkak.morning.llm.SummaryInput;
import net.zakkak.morning.llm.SummaryVerdict;
import net.zakkak.morning.llm.SummaryVerdictItem;

/** Spec 004 US2, research R5. */
class SummaryServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-25T08:05:00Z"), ZoneOffset.UTC);
    private static final String TOKEN = "ghp_" + "b".repeat(36);

    @TempDir
    Path dir;

    static final class FakeAnalyst implements SummaryAnalyst {
        final List<SummaryInput> inputs = new ArrayList<>();
        List<SummaryVerdictItem> answer = List.of();
        RuntimeException failure;

        @Override
        public Result<SummaryVerdict> rank(SummaryInput input) {
            inputs.add(input);
            if (failure != null) {
                throw failure;
            }
            return Result.<SummaryVerdict> builder().content(new SummaryVerdict(answer)).tokenUsage(new TokenUsage(2000, 300))
                    .build();
        }

        @Override
        public String model() {
            return "fake-deep";
        }
    }

    private static Item item(int n) {
        return new Item("i" + n, Category.REVIEWS, "s", "quarkusio/quarkus#" + n, "https://github.com/quarkusio/quarkus/pull/" + n,
                "Title " + n, "score 1.0", "CI green, no other reviews");
    }

    private static SummaryReport report(Item... items) {
        return new SummaryReport("summary", CLOCK.instant(), List.of(), List.of(items), Map.of(), List.of(), List.of(), null,
                null, RunTotal.NONE, List.of());
    }

    private SummaryService service(FakeAnalyst a, int budget, Optional<LlmError> prior) {
        return new SummaryService(a, new CacheStore(dir, false), CLOCK, budget, prior);
    }

    private static List<String> ids(List<Ranked> r) {
        return r.stream().map(x -> x.item().id()).toList();
    }

    @Test
    void ranksByIdAndKeepsWhatItLeftOut() {
        FakeAnalyst a = new FakeAnalyst();
        a.answer = List.of(new SummaryVerdictItem("i3", "unblocks a release"), new SummaryVerdictItem(" i1 ", "two-line\nwhy"),
                new SummaryVerdictItem("i99", "made up"), new SummaryVerdictItem("i3", "again"));
        SummaryService.Outcome o = service(a, 15, Optional.empty()).rank(report(item(1), item(2), item(3), item(4)));
        SummaryReport r = o.report();
        assertEquals(List.of("i3", "i1"), ids(r.ranked()));
        assertEquals("two-line", r.ranked().get(1).why());
        assertEquals("https://github.com/quarkusio/quarkus/pull/3", r.ranked().get(0).item().url(), "the link is ours");
        assertEquals(List.of("i2", "i4"), r.unranked().stream().map(Item::id).toList());
        assertEquals(2, r.warnings().size(), "unknown i99 and repeated i3");
        assertEquals("ANALYSED", r.llmState());
        assertEquals(1, r.llm().calls());
        assertEquals(2000, r.llm().inputTokens());
        assertTrue(o.error().isEmpty());
    }

    @Test
    void inputIsSmallAndRedacted() throws Exception {
        FakeAnalyst a = new FakeAnalyst();
        Item secret = new Item("i1", Category.MY_CI_FAILURES, "s", "o/r#1", "u", "Title with " + TOKEN, "CI_FAILURE",
                "failing: " + "x".repeat(500));
        List<Item> items = new ArrayList<>(List.of(secret));
        IntStream.rangeClosed(2, 30).forEach(n -> items.add(item(n)));
        service(a, 15, Optional.empty()).rank(report(items.toArray(Item[]::new)));
        SummaryInput in = a.inputs.get(0);
        assertFalse(in.items().get(0).title().contains(TOKEN));
        assertEquals(SummaryService.MAX_REASON, in.items().get(0).reason().length());
        String json = new ObjectMapper().writeValueAsString(in);
        assertTrue(json.length() <= 12_000, "about 3k tokens or less: " + json.length());
        assertFalse(json.contains("url"), "no links go to the LLM");
    }

    @Test
    void secondRunIsCached() {
        FakeAnalyst a = new FakeAnalyst();
        a.answer = List.of(new SummaryVerdictItem("i2", "first"));
        service(a, 15, Optional.empty()).rank(report(item(1), item(2)));
        SummaryReport again = service(a, 0, Optional.empty()).rank(report(item(1), item(2))).report();
        assertEquals(1, a.inputs.size());
        assertEquals("CACHED", again.llmState());
        assertEquals(List.of("i2"), ids(again.ranked()));
        assertEquals(1, again.llm().cachedHits());
    }

    @Test
    void noBudgetOrAnEarlierErrorMeansNoCall() {
        FakeAnalyst a = new FakeAnalyst();
        assertEquals("BUDGET", service(a, 0, Optional.empty()).rank(report(item(1))).report().llmState());
        assertEquals("LLM_ERROR", service(a, 15, Optional.of(new LlmError(LlmError.Kind.KEY_REJECTED, "HTTP 401")))
                .rank(report(item(1))).report().llmState());
        assertEquals(0, a.inputs.size());
        assertEquals(0, service(a, 15, Optional.empty()).rank(report()).report().items().size(), "nothing to rank, no call");
        assertEquals(0, a.inputs.size());
    }

    @Test
    void failures() {
        FakeAnalyst a = new FakeAnalyst();
        a.failure = new RuntimeException(new HttpException(500, "secret"));
        SummaryService.Outcome o = service(a, 15, Optional.empty()).rank(report(item(1)));
        assertEquals("LLM_ERROR", o.report().llmState());
        assertEquals(new LlmError(LlmError.Kind.REQUEST_FAILED, "HTTP 500"), o.error().orElseThrow());
        assertTrue(o.report().ranked().isEmpty());

        a.failure = new OutputParsingException("Failed to parse \"x\" into SummaryVerdict", null);
        SummaryService.Outcome unreadable = service(a, 15, Optional.empty()).rank(report(item(1)));
        assertEquals("UNREADABLE", unreadable.report().llmState());
        assertTrue(unreadable.error().isEmpty(), "not an LLM error");
        assertEquals(List.of("the LLM's ranking could not be read; showing the rule order"), unreadable.report().warnings());
    }
}
