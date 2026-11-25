package net.zakkak.morning.summary;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.service.Result;
import dev.langchain4j.service.output.OutputParsingException;
import net.zakkak.morning.cache.CacheStore;
import net.zakkak.morning.cache.CacheStore.Kind;
import net.zakkak.morning.cache.Entries.RankedEntry;
import net.zakkak.morning.cache.Entries.SummaryEntry;
import net.zakkak.morning.config.SecretPatterns;
import net.zakkak.morning.llm.LlmError;
import net.zakkak.morning.llm.LlmErrors;
import net.zakkak.morning.llm.LlmUsage;
import net.zakkak.morning.llm.SummaryAnalyst;
import net.zakkak.morning.llm.SummaryInput;
import net.zakkak.morning.llm.SummaryInputItem;
import net.zakkak.morning.llm.SummaryVerdict;
import net.zakkak.morning.llm.SummaryVerdictItem;

/**
 * US2 (research R5): one {@code deep} call ranks the item ids. Titles and links stay ours; items
 * the LLM leaves out are listed, never dropped. Cached by input, within what is left of the budget.
 */
public final class SummaryService {

    static final int MAX_WHY = 120;
    static final int MAX_REASON = 200;
    private static final ObjectMapper JSON = new ObjectMapper();

    public record Outcome(SummaryReport report, Optional<LlmError> error) {
    }

    private final SummaryAnalyst analyst;
    private final CacheStore cache;
    private final Clock clock;
    private final int budget;
    private final Optional<LlmError> prior;

    /**
     * @param budget the calls left after the rest of the run
     * @param prior an LLM error earlier in the run: no call, and the list says so
     */
    public SummaryService(SummaryAnalyst analyst, CacheStore cache, Clock clock, int budget, Optional<LlmError> prior) {
        this.analyst = analyst;
        this.cache = cache;
        this.clock = clock;
        this.budget = budget;
        this.prior = prior;
    }

    public Outcome rank(SummaryReport report) {
        if (report.items().isEmpty()) {
            return new Outcome(report, Optional.empty());
        }
        SummaryInput input = input(report.items());
        String key = cacheKey(input);
        Optional<SummaryEntry> hit = cache.get(Kind.SUMMARY, key, SummaryEntry.class);
        if (hit.isPresent()) {
            List<String> warnings = new ArrayList<>();
            List<SummaryVerdictItem> items = hit.get().items().stream().map(e -> new SummaryVerdictItem(e.id(), e.why())).toList();
            return done(report, items, "CACHED", new LlmUsage(0, 1, 0, 0, 0, null), warnings, Optional.empty());
        }
        if (prior.isPresent()) {
            return new Outcome(report.withLlm(List.of(), List.of(), "LLM_ERROR", LlmUsage.NONE, List.of()), Optional.empty());
        }
        if (budget <= 0) {
            return new Outcome(report.withLlm(List.of(), List.of(), "BUDGET", new LlmUsage(0, 0, 1, 0, 0, null), List.of()),
                    Optional.empty());
        }
        try {
            Result<SummaryVerdict> result = analyst.rank(input);
            TokenUsage usage = result.tokenUsage();
            long in = usage == null || usage.inputTokenCount() == null ? 0 : usage.inputTokenCount();
            long out = usage == null || usage.outputTokenCount() == null ? 0 : usage.outputTokenCount();
            List<SummaryVerdictItem> items = result.content() == null || result.content().items() == null ? List.of()
                    : result.content().items();
            List<RankedEntry> entries = items.stream().map(i -> new RankedEntry(i.id(), i.why())).toList();
            cache.put(Kind.SUMMARY, key, new SummaryEntry(key, entries, analyst.model(), in, out, clock.instant()));
            return done(report, items, "ANALYSED", new LlmUsage(1, 0, 0, in, out, null), new ArrayList<>(), Optional.empty());
        } catch (OutputParsingException e) {
            // the provider answered, but not in the asked shape: not a provider failure (003 research R11)
            return new Outcome(report.withLlm(List.of(), List.of(), "UNREADABLE", new LlmUsage(1, 0, 0, 0, 0, null),
                    List.of("the LLM's ranking could not be read; showing the rule order")), Optional.empty());
        } catch (RuntimeException e) {
            LlmError error = LlmErrors.classify(e);
            return new Outcome(report.withLlm(List.of(), List.of(), "LLM_ERROR", new LlmUsage(1, 0, 0, 0, 0, error), List.of()),
                    Optional.of(error));
        }
    }

    private static Outcome done(SummaryReport report, List<SummaryVerdictItem> items, String state, LlmUsage usage,
            List<String> warnings, Optional<LlmError> error) {
        Map<String, Item> byId = new LinkedHashMap<>();
        report.items().forEach(i -> byId.put(i.id(), i));
        List<Ranked> ranked = new ArrayList<>();
        for (SummaryVerdictItem v : items) {
            String id = v.id() == null ? "" : v.id().strip();
            Item item = byId.remove(id);
            if (item == null) {
                warnings.add("the LLM ranked an unknown or repeated item \"" + cut(SecretPatterns.redact(id), 20) + "\"; ignored");
                continue;
            }
            ranked.add(new Ranked(item, oneLine(v.why())));
        }
        List<Item> unranked = ranked.isEmpty() ? List.of() : List.copyOf(byId.values());
        return new Outcome(report.withLlm(ranked, unranked, state, usage, warnings), error);
    }

    static SummaryInput input(List<Item> items) {
        return new SummaryInput(items.stream().map(i -> new SummaryInputItem(i.id(), i.category().name(),
                SecretPatterns.redact(i.ref()), i.title() == null ? null : SecretPatterns.redact(i.title()), i.state(),
                cut(SecretPatterns.redact(i.reason()), MAX_REASON))).toList());
    }

    static String oneLine(String why) {
        if (why == null) {
            return "";
        }
        String line = why.strip().lines().map(String::strip).filter(l -> !l.isEmpty()).findFirst().orElse("");
        return cut(line, MAX_WHY);
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private String cacheKey(SummaryInput input) {
        try {
            String text = SummaryAnalyst.PROMPT_VERSION + "\n" + analyst.model() + "\n" + JSON.writeValueAsString(input);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException | JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
