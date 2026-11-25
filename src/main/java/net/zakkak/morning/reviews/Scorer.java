package net.zakkak.morning.reviews;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import net.zakkak.morning.config.ReviewCandidatesSection;
import net.zakkak.morning.prs.Mergeable;
import net.zakkak.morning.prs.ReviewDecision;

/** Research R6: {@code score = Σ weight × feature}, then a deterministic order. */
public final class Scorer {

    /** Additions plus deletions at or below this are "small". Fixed for now (roadmap item 10). */
    public static final int SMALL_LINES = 200;
    /** Days after which the age term is at its full weight. */
    public static final int AGE_CAP_DAYS = 30;

    /** Score descending, then the older PR, then the lower number. */
    public static final Comparator<Candidate> ORDER = Comparator.comparingDouble(Candidate::score).reversed()
            .thenComparing(c -> c.pr().createdAt())
            .thenComparingInt(c -> c.pr().number());

    private final Weights weights;
    private final Set<String> onHold;
    private final Clock clock;

    public Scorer(Weights weights, List<String> onHoldLabels, Clock clock) {
        this.weights = weights;
        this.onHold = onHoldLabels.stream().map(l -> l.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        this.clock = clock;
    }

    public Candidate candidate(Match m, PrDetails d, MyReviews.Verdict v, List<String> why) {
        ScannedPr pr = m.pr();
        CiState ci = CiState.of(d.rollup());
        List<ScoreTerm> terms = new ArrayList<>();
        for (String key : ReviewCandidatesSection.WEIGHT_KEYS) {
            double feature = switch (key) {
                case "review-requested" -> has(v, Reason.Kind.REVIEW_REQUESTED);
                case "re-review" -> has(v, Reason.Kind.RE_REVIEW);
                case "ci-green" -> ci == CiState.GREEN ? 1 : 0;
                case "approved-awaiting-more" -> v.approvals() > 0 && d.reviewDecision() == ReviewDecision.REVIEW_REQUIRED ? 1 : 0;
                case "small" -> !m.tooBig() && pr.additions() + pr.deletions() <= SMALL_LINES ? 1 : 0;
                case "mergeable" -> d.mergeable() == Mergeable.MERGEABLE ? 1 : 0;
                case "age" -> age(pr);
                case "on-hold" -> pr.labels().stream().anyMatch(l -> onHold.contains(l.toLowerCase(Locale.ROOT))) ? 1 : 0;
                default -> throw new IllegalStateException(key);
            };
            double value = round(weights.get(key) * feature, 100);
            if (value != 0) {
                terms.add(new ScoreTerm(key, value));
            }
        }
        double score = round(terms.stream().mapToDouble(ScoreTerm::value).sum(), 10);
        return new Candidate(pr, d, v.reasons(), m.matchingPaths(), m.tooBig(), ci, v.approvals(), why, score, terms, null);
    }

    private static double has(MyReviews.Verdict v, Reason.Kind kind) {
        return v.reasons().stream().anyMatch(r -> r.kind() == kind) ? 1 : 0;
    }

    private double age(ScannedPr pr) {
        double days = Duration.between(pr.createdAt(), clock.instant()).toMinutes() / (24.0 * 60);
        return Math.max(0, Math.min(days, AGE_CAP_DAYS)) / AGE_CAP_DAYS;
    }

    /** Scores are shown with one decimal, and sorted as shown, so the order matches what the user reads. */
    private static double round(double v, int scale) {
        return Math.round(v * scale) / (double) scale;
    }
}
