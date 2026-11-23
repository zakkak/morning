package net.zakkak.morning.ci;

import java.util.List;

/** A failed job's tracking issue and the known issues referenced from it (FR-003). */
public record TrackedIssue(IssueRef ref, List<KnownIssue> knownIssues) {
    public TrackedIssue {
        knownIssues = List.copyOf(knownIssues);
    }

    public TrackedIssue withKnownIssues(List<KnownIssue> known) {
        return new TrackedIssue(ref, known);
    }
}
