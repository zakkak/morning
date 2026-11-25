package net.zakkak.morning.llm;

import java.util.List;

/**
 * The input of one review-hint call (data-model.md). Every string is redacted; the title and body
 * are untrusted text written by the PR author.
 *
 * @param bodyExcerpt at most 2 KB of the PR body
 * @param reasons why the PR is listed, as shown in the Why column
 * @param matchingPaths at most 30 changed files that match the section's globs
 */
public record ReviewHintInput(String repo, int number, String title, String bodyExcerpt, List<String> reasons,
        List<String> matchingPaths, Interests interests) {
}
