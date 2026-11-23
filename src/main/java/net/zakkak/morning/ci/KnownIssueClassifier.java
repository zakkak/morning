package net.zakkak.morning.ci;

import java.util.List;

/** FR-004, research R6: the first rule that applies wins. Labels are deliberately ignored. */
public final class KnownIssueClassifier {

    private KnownIssueClassifier() {
    }

    /**
     * @param kind        ISSUE or PR
     * @param state       OPEN or CLOSED for issues; OPEN, CLOSED or MERGED for PRs
     * @param stateReason COMPLETED, NOT_PLANNED, DUPLICATE, REOPENED or null
     */
    public static KnownIssueStatus classify(String kind, String state, String stateReason, List<String> assignees,
            List<LinkedPr> prs) {
        if ("PR".equals(kind)) {
            return switch (state) {
                case "MERGED" -> KnownIssueStatus.PR_MERGED;
                case "CLOSED" -> KnownIssueStatus.PR_CLOSED;
                default -> KnownIssueStatus.PR_OPEN;
            };
        }
        boolean closingPrMerged = prs.stream().anyMatch(p -> p.closes() && "MERGED".equals(p.state()));
        if ("CLOSED".equals(state)) {
            if ("NOT_PLANNED".equals(stateReason) || "DUPLICATE".equals(stateReason)) {
                return closingPrMerged ? KnownIssueStatus.FIXED : KnownIssueStatus.CLOSED_NOT_PLANNED;
            }
            return KnownIssueStatus.FIXED;
        }
        if (closingPrMerged) {
            return KnownIssueStatus.FIXED;
        }
        if (prs.stream().anyMatch(p -> "OPEN".equals(p.state()))) {
            return KnownIssueStatus.FIX_IN_PROGRESS;
        }
        return assignees.isEmpty() ? KnownIssueStatus.NEEDS_OWNER : KnownIssueStatus.BEING_WORKED_ON;
    }
}
