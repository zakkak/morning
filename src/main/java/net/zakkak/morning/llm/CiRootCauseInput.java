package net.zakkak.morning.llm;

import java.util.List;

/**
 * What the root-cause call sees (contracts/llm.md): compact, redacted, no credentials.
 *
 * @param jobIds  the IDs {@code moreLog} accepts
 * @param excerpt the log excerpt, at most about 8k tokens, redacted
 */
public record CiRootCauseInput(String repo, String workflow, String branch, List<String> jobNames, List<Long> jobIds,
        String excerpt, List<CandidateIssue> candidates) {
    public CiRootCauseInput {
        jobNames = List.copyOf(jobNames);
        jobIds = List.copyOf(jobIds);
        candidates = List.copyOf(candidates);
    }
}
