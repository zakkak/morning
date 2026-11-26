package net.zakkak.morning.prs;

import java.time.Instant;
import java.util.List;

import net.zakkak.morning.llm.LlmUsage;

/**
 * The result of one {@code my-prs} section.
 *
 * @param prs sorted by group, then oldest update first
 * @param apiRequests GitHub requests made (SC-001)
 * @param warnings non-fatal notes, e.g. results truncated
 * @param llm the section's LLM use (US2); null when the LLM was not used
 */
public record MyPrsReport(String section, Instant generatedAt, List<PullRequestStatus> prs, int apiRequests,
        List<String> warnings, LlmUsage llm) {
    public MyPrsReport {
        prs = List.copyOf(prs);
        warnings = List.copyOf(warnings);
    }

    public MyPrsReport(String section, Instant generatedAt, List<PullRequestStatus> prs, int apiRequests,
            List<String> warnings) {
        this(section, generatedAt, prs, apiRequests, warnings, null);
    }

    public MyPrsReport withPrs(List<PullRequestStatus> prs) {
        return new MyPrsReport(section, generatedAt, prs, apiRequests, warnings, llm);
    }

    /** Adds LLM use, more GitHub requests and warnings after the verdicts (US2). */
    public MyPrsReport withLlm(LlmUsage llm, int moreRequests, List<String> moreWarnings) {
        List<String> all = new java.util.ArrayList<>(warnings);
        all.addAll(moreWarnings);
        return new MyPrsReport(section, generatedAt, prs, apiRequests + moreRequests, all, llm);
    }
}
