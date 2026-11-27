package net.zakkak.morning.llm;

import java.util.List;

import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * What the root-cause call sees (contracts/llm.md): compact, redacted, no credentials.
 *
 * <p>Registered for reflection with everything reachable from it, because JSON reading or
 * writing starts here; a new type outside this graph needs the same annotation (ADR-0011).
 *
 * @param jobIds  the IDs {@code moreLog} accepts
 * @param excerpt the log excerpt, at most about 8k tokens, redacted
 */
@RegisterForReflection(registerFullHierarchy = true)
public record CiRootCauseInput(String repo, String workflow, String branch, List<String> jobNames, List<Long> jobIds,
        String excerpt, List<CandidateIssue> candidates) {
    public CiRootCauseInput {
        jobNames = List.copyOf(jobNames);
        jobIds = List.copyOf(jobIds);
        candidates = List.copyOf(candidates);
    }
}
