package net.zakkak.morning.ci;

import java.util.List;

/**
 * An issue or PR referenced from a tracking issue's current failure streak (research R6).
 *
 * @param kind ISSUE or PR
 */
public record KnownIssue(IssueRef ref, String url, String title, String kind, String state, String stateReason,
        List<String> assignees, List<LinkedPr> linkedPrs, KnownIssueStatus status) {
    public KnownIssue {
        assignees = List.copyOf(assignees);
        linkedPrs = List.copyOf(linkedPrs);
    }
}
