package net.zakkak.morning.llm;

/** A known issue the failure might match: {@code ref} is {@code owner/repo#N}. */
public record CandidateIssue(String ref, String title, String status) {
}
