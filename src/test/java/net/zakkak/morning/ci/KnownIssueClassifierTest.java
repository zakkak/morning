package net.zakkak.morning.ci;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

class KnownIssueClassifierTest {

    private static final IssueRef PR = new IssueRef("o/r", 2);

    private static KnownIssueStatus issue(String state, String reason, List<String> assignees, List<LinkedPr> prs) {
        return KnownIssueClassifier.classify("ISSUE", state, reason, assignees, prs);
    }

    @Test
    void rulesInOrder() {
        assertEquals(KnownIssueStatus.FIXED, issue("CLOSED", "COMPLETED", List.of(), List.of()));
        assertEquals(KnownIssueStatus.FIXED, issue("OPEN", null, List.of(), List.of(new LinkedPr(PR, "MERGED", true))),
                "open, but its closing PR is merged");
        assertEquals(KnownIssueStatus.CLOSED_NOT_PLANNED, issue("CLOSED", "NOT_PLANNED", List.of(), List.of()));
        assertEquals(KnownIssueStatus.CLOSED_NOT_PLANNED, issue("CLOSED", "DUPLICATE", List.of(), List.of()));
        assertEquals(KnownIssueStatus.FIX_IN_PROGRESS, issue("OPEN", null, List.of(), List.of(new LinkedPr(PR, "OPEN", true))));
        assertEquals(KnownIssueStatus.FIX_IN_PROGRESS, issue("OPEN", null, List.of("a"), List.of(new LinkedPr(PR, "OPEN", false))),
                "a cross-referencing open PR also counts");
        assertEquals(KnownIssueStatus.BEING_WORKED_ON, issue("OPEN", null, List.of("a"), List.of(new LinkedPr(PR, "CLOSED", true))));
        assertEquals(KnownIssueStatus.NEEDS_OWNER, issue("OPEN", "REOPENED", List.of(), List.of()));
        assertEquals(KnownIssueStatus.BEING_WORKED_ON, issue("OPEN", null, List.of("a"), List.of(new LinkedPr(PR, "MERGED", false))),
                "a merged PR that only mentions the issue does not fix it");
    }

    @Test
    void referencedPrs() {
        assertEquals(KnownIssueStatus.PR_OPEN, KnownIssueClassifier.classify("PR", "OPEN", null, List.of(), List.of()));
        assertEquals(KnownIssueStatus.PR_MERGED, KnownIssueClassifier.classify("PR", "MERGED", null, List.of(), List.of()));
        assertEquals(KnownIssueStatus.PR_CLOSED, KnownIssueClassifier.classify("PR", "CLOSED", null, List.of(), List.of()));
    }
}
