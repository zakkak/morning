package net.zakkak.morning.llm;

/** One changed file of a PR, as the relatedness call sees it (001 data-model.md). */
public record ChangedFile(String path, int additions, int deletions) {
}
