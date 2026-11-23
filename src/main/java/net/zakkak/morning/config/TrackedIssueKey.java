package net.zakkak.morning.config;

import java.util.List;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * One tracking-issue entry of the {@code workflow-inputs} strategy (ADR-0009): the logged input
 * holding the issue number, where the issue lives, and which failed jobs it tracks.
 *
 * @param key     the logged input name, for example {@code issue-number}
 * @param repo    a fixed issue repository; mutually exclusive with {@code repoKey}
 * @param repoKey a logged input holding the issue repository; neither given means the section's repo
 * @param jobs    substrings of job names; absent means every failed job under the prefix
 */
public record TrackedIssueKey(
        @NotNull @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "must be an input name") String key,
        @Pattern(regexp = Patterns.REPO, message = "must be owner/name") String repo,
        @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "must be an input name") String repoKey,
        List<String> jobs) {

    public TrackedIssueKey {
        jobs = jobs == null ? List.of() : List.copyOf(jobs);
    }
}
