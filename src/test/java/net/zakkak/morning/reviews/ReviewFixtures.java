package net.zakkak.morning.reviews;

import java.time.Instant;
import java.util.List;

import net.zakkak.morning.config.ReviewCandidatesSection;
import net.zakkak.morning.prs.Mergeable;
import net.zakkak.morning.prs.ReviewDecision;
import net.zakkak.morning.prs.RollupState;

/** Hand-built records for the unit tests. */
final class ReviewFixtures {

    static final String ME = "zakkak";
    static final Instant NOW = Instant.parse("2026-11-24T08:00:00Z");

    private ReviewFixtures() {
    }

    static ReviewCandidatesSection section(List<String> labels, List<String> paths, List<String> keywords) {
        return new ReviewCandidatesSection("s", "quarkusio/quarkus", labels, paths, keywords, null,
                List.of("triage/on-ice"), null, null);
    }

    static ScannedPr pr(int number, String title, List<String> labels, List<String> paths) {
        return new ScannedPr("PR_" + number, number, title, "https://github.com/quarkusio/quarkus/pull/" + number,
                NOW.minusSeconds(86_400L * 10), "someone", 10, 5, paths.size(), labels, paths, List.of());
    }

    static ScannedPr with(ScannedPr p, int changedFiles, List<String> requested, Instant createdAt, int additions) {
        return new ScannedPr(p.id(), p.number(), p.title(), p.url(), createdAt, p.author(), additions, p.deletions(),
                changedFiles, p.labels(), p.paths(), requested);
    }

    /** Details with no dates and no activity: MyReviews falls back to comparing commits. */
    static PrDetails details(String id, RollupState rollup, Mergeable mergeable, ReviewDecision decision,
            List<OpinionatedReview> reviews) {
        return new PrDetails(id, mergeable, decision, "head", rollup, reviews, null, null, List.of(), null, List.of());
    }

    static PrDetails details(List<OpinionatedReview> reviews, Instant headCommittedAt, List<Activity> activity) {
        return new PrDetails("PR_1", Mergeable.MERGEABLE, ReviewDecision.REVIEW_REQUIRED, "head", RollupState.SUCCESS, reviews,
                NOW, headCommittedAt, activity, null, List.of());
    }
}
