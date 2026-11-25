package net.zakkak.morning.reviews;

import java.util.ArrayList;
import java.util.List;

/**
 * Research R5: my latest opinionated review on the head commit hides a PR (it is the author's
 * turn); one on an older commit makes it a re-review.
 */
public final class MyReviews {

    /** @param approvals approvals by others */
    public record Verdict(boolean hidden, List<Reason> reasons, int approvals) {

        public Verdict {
            reasons = List.copyOf(reasons);
        }
    }

    private MyReviews() {
    }

    public static Verdict apply(Match match, PrDetails details, String viewer) {
        int approvals = 0;
        OpinionatedReview mine = null;
        for (OpinionatedReview r : details.latestReviews()) {
            if (r.author() != null && r.author().equalsIgnoreCase(viewer)) {
                mine = r;
            } else if (r.state() == ReviewState.APPROVED) {
                approvals++;
            }
        }
        List<Reason> reasons = new ArrayList<>(match.reasons());
        if (mine != null) {
            if (mine.commitOid() != null && mine.commitOid().equals(details.headOid())) {
                return new Verdict(true, reasons, approvals);
            }
            int at = !reasons.isEmpty() && reasons.get(0).kind() == Reason.Kind.REVIEW_REQUESTED ? 1 : 0;
            reasons.add(at, Reason.RE_REVIEW);
        }
        return new Verdict(false, reasons, approvals);
    }
}
