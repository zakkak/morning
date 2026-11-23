package net.zakkak.morning.ci;

/** FR-004 (research R6). The {@code PR_*} values are for references that are themselves PRs. */
public enum KnownIssueStatus {
    FIXED("Fixed"),
    CLOSED_NOT_PLANNED("Closed (not planned)"),
    FIX_IN_PROGRESS("Fix in progress"),
    BEING_WORKED_ON("Being worked on"),
    NEEDS_OWNER("Needs owner"),
    PR_OPEN("PR open"),
    PR_MERGED("PR merged"),
    PR_CLOSED("PR closed");

    private final String label;

    KnownIssueStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
