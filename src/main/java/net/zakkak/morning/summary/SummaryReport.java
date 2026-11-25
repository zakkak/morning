package net.zakkak.morning.summary;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import net.zakkak.morning.llm.LlmUsage;

/**
 * The summary (contracts/output-json.md, {@code morning.summary/1}).
 *
 * @param moreReviews per review section, how many candidates beyond the top 5 were left out
 * @param ranked empty unless the LLM ranked the items
 * @param unranked items the LLM left out, in rule order
 * @param llmState null without the LLM; else ANALYSED, CACHED, BUDGET, LLM_ERROR or UNREADABLE
 * @param llm null without the LLM
 */
public record SummaryReport(String section, Instant generatedAt, List<Source> sources, List<Item> items,
        Map<String, Integer> moreReviews, List<Ranked> ranked, List<Item> unranked, String llmState, LlmUsage llm,
        RunTotal runTotal, List<String> warnings) {

    public SummaryReport {
        sources = List.copyOf(sources);
        items = List.copyOf(items);
        moreReviews = Map.copyOf(moreReviews);
        ranked = List.copyOf(ranked);
        unranked = List.copyOf(unranked);
        warnings = List.copyOf(warnings);
    }

    public SummaryReport withLlm(List<Ranked> r, List<Item> u, String state, LlmUsage usage, List<String> moreWarnings) {
        List<String> w = new ArrayList<>(warnings);
        w.addAll(moreWarnings);
        return new SummaryReport(section, generatedAt, sources, items, moreReviews, r, u, state, usage, runTotal, w);
    }

    public SummaryReport withRunTotal(RunTotal total) {
        return new SummaryReport(section, generatedAt, sources, items, moreReviews, ranked, unranked, llmState, llm, total,
                warnings);
    }
}
