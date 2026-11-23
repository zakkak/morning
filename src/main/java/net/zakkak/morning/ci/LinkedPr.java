package net.zakkak.morning.ci;

/**
 * A PR linked to a known issue.
 *
 * @param state  OPEN, CLOSED or MERGED
 * @param closes from {@code closedByPullRequestsReferences} (true) or a cross-reference (false)
 */
public record LinkedPr(IssueRef ref, String state, boolean closes) {
}
