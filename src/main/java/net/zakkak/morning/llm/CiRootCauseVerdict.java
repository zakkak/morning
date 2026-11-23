package net.zakkak.morning.llm;

import dev.langchain4j.model.output.structured.Description;

/** The structured output of the root-cause call (contracts/llm.md). */
public record CiRootCauseVerdict(
        @Description("The ref (owner/repo#N) of the candidate known issue this failure matches, or null if none matches") String matchedIssue,
        @Description("The most likely root cause, at most 3 sentences") String rootCause,
        @Description("LOW, MEDIUM or HIGH, reflecting how strongly the evidence supports the root cause") Confidence confidence) {

    public enum Confidence {
        LOW,
        MEDIUM,
        HIGH
    }
}
