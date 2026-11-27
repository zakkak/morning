package net.zakkak.morning.llm;

import java.util.List;

import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * The input of one review-hint call (data-model.md, research R10). Every string is redacted; the
 * title, body and comments are untrusted text from GitHub.
 *
 * <p>Registered for reflection with everything reachable from it, because JSON reading or
 * writing starts here; a new type outside this graph needs the same annotation (ADR-0011).
 *
 * @param facts the Why column, written by code: the hint must not repeat them
 * @param bodyExcerpt at most 2 KB of the PR body
 * @param matchingPaths at most 30 changed files that match the section's globs
 * @param failingChecks at most 20 names of the head commit's failing checks
 * @param comments at most the last 8 comments, oldest first
 */
@RegisterForReflection(registerFullHierarchy = true)
public record ReviewHintInput(String repo, int number, String title, String reviewer, List<String> facts,
        String bodyExcerpt, List<String> matchingPaths, List<String> failingChecks, List<HintComment> comments,
        Interests interests) {
}
