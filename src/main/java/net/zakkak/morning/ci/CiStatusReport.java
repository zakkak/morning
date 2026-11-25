package net.zakkak.morning.ci;

import java.time.Instant;
import java.util.List;
import java.util.function.UnaryOperator;

import net.zakkak.morning.llm.LlmUsage;

/** The result of one {@code ci-status} section. */
public record CiStatusReport(String section, String repo, Instant from, Instant to, Instant generatedAt,
        List<RunGroup> groups, List<GroupSummary> green, List<GroupSummary> cancelled, LlmUsage llm,
        List<String> warnings, int restRequests, int graphqlRequests) {

    public CiStatusReport {
        groups = List.copyOf(groups);
        green = List.copyOf(green);
        cancelled = List.copyOf(cancelled);
        warnings = List.copyOf(warnings);
    }

    /** True if an LLM error left any row of this report unanalysed. */
    public boolean hasLlmErrorRows() {
        return groups.stream().flatMap(g -> g.failed().stream())
                .anyMatch(f -> f.rootCause().state() == RootCause.State.NOT_ANALYSED_LLM_ERROR);
    }

    public CiStatusReport mapGroups(UnaryOperator<RunGroup> f) {
        return new CiStatusReport(section, repo, from, to, generatedAt, groups.stream().map(f).toList(), green,
                cancelled, llm, warnings, restRequests, graphqlRequests);
    }

    public CiStatusReport withLlm(LlmUsage usage) {
        return new CiStatusReport(section, repo, from, to, generatedAt, groups, green, cancelled, usage, warnings,
                restRequests, graphqlRequests);
    }

    public CiStatusReport withWarnings(List<String> more, int moreGraphql) {
        List<String> all = new java.util.ArrayList<>(warnings);
        all.addAll(more);
        return new CiStatusReport(section, repo, from, to, generatedAt, groups, green, cancelled, llm, all,
                restRequests, graphqlRequests + moreGraphql);
    }
}
