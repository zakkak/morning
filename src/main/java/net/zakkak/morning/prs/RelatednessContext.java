package net.zakkak.morning.prs;

import java.util.List;
import java.util.Map;

import net.zakkak.morning.llm.ChangedFile;

/**
 * What {@code pr-relatedness.graphql} returns (research R14, R15).
 *
 * @param files  by PR node ID: at most 100 changed files
 * @param fileCount by PR node ID: {@code PullRequest.changedFiles}, which may be more than 100
 * @param checkTexts by check run node ID: title, summary and text, joined by blank lines
 */
public record RelatednessContext(Map<String, List<ChangedFile>> files, Map<String, Integer> fileCount,
        Map<String, String> checkTexts) {

    public static final RelatednessContext EMPTY = new RelatednessContext(Map.of(), Map.of(), Map.of());

    public RelatednessContext {
        files = Map.copyOf(files);
        fileCount = Map.copyOf(fileCount);
        checkTexts = Map.copyOf(checkTexts);
    }
}
