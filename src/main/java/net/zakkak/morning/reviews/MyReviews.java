package net.zakkak.morning.reviews;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Research R5, refined in R10: a PR is waiting on its author when my latest review or comment is
 * newer than its head commit. Otherwise, my latest approval or change request on an older commit
 * makes it a re-review.
 */
public final class MyReviews {

    /**
     * @param blocked why the PR waits on its author, or null when it is listed
     * @param mine my latest opinionated review, or null
     * @param approvals approvals by others
     */
    public record Verdict(String blocked, List<Reason> reasons, int approvals, OpinionatedReview mine) {

        public Verdict {
            reasons = List.copyOf(reasons);
        }

        public boolean hidden() {
            return blocked != null;
        }
    }

    private MyReviews() {
    }

    public static Verdict apply(Match match, PrDetails details, String viewer) {
        int approvals = 0;
        OpinionatedReview mine = null;
        for (OpinionatedReview r : details.latestReviews()) {
            if (isMe(r.author(), viewer)) {
                mine = r;
            } else if (r.state() == ReviewState.APPROVED) {
                approvals++;
            }
        }
        List<Reason> reasons = new ArrayList<>(match.reasons());
        Instant myLast = details.activity().stream().filter(a -> isMe(a.author(), viewer)).map(Activity::at)
                .filter(t -> t != null).max(Instant::compareTo).orElse(null);
        boolean authorsTurn = details.headCommittedAt() != null
                ? myLast != null && !myLast.isBefore(details.headCommittedAt())
                // no commit date: fall back to the commit of my review (research R5)
                : mine != null && mine.commitOid() != null && mine.commitOid().equals(details.headOid());
        if (authorsTurn) {
            String why = mine == null ? "you commented"
                    : mine.state() == ReviewState.CHANGES_REQUESTED ? "you requested changes" : "you approved";
            return new Verdict(why, reasons, approvals, mine);
        }
        if (mine != null && (mine.commitOid() == null || !mine.commitOid().equals(details.headOid()))) {
            int at = !reasons.isEmpty() && reasons.get(0).kind() == Reason.Kind.REVIEW_REQUESTED ? 1 : 0;
            reasons.add(at, Reason.RE_REVIEW);
        }
        return new Verdict(null, reasons, approvals, mine);
    }

    static boolean isMe(String author, String viewer) {
        return author != null && author.equalsIgnoreCase(viewer);
    }
}
