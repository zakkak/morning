package net.zakkak.morning.reviews;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import net.zakkak.morning.prs.Mergeable;

/**
 * The Why column (research R10): facts that say how quickly my review could unblock a PR, written
 * by code, never by the LLM. For example "review requested from you, CI green, no other reviews".
 */
public final class WhyFacts {

    /** No update for this long makes a PR "stalled". */
    public static final int STALLED_DAYS = 30;

    private static final DateTimeFormatter SAME_YEAR = DateTimeFormatter.ofPattern("MM-dd").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter OTHER_YEAR = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);

    private WhyFacts() {
    }

    public static List<String> of(Match m, PrDetails d, MyReviews.Verdict v, String viewer, List<String> onHoldLabels,
            Instant now) {
        List<String> facts = new ArrayList<>();
        if (v.reasons().contains(Reason.REVIEW_REQUESTED)) {
            facts.add("review requested from you");
        }
        if (v.reasons().contains(Reason.RE_REVIEW)) {
            String pushed = d.headCommittedAt() == null ? "" : " on " + date(d.headCommittedAt(), now);
            facts.add(v.mine().state() == ReviewState.CHANGES_REQUESTED
                    ? "you requested changes; the author pushed" + pushed
                    : "you approved; new commits" + (pushed.isEmpty() ? " since" : pushed));
        }
        facts.add(switch (CiState.of(d.rollup())) {
            case GREEN -> "CI green";
            case FAILING -> "CI failing";
            case PENDING -> "CI running";
            case NONE -> "no CI";
        });
        List<String> approved = new ArrayList<>();
        List<String> changes = new ArrayList<>();
        for (OpinionatedReview r : d.latestReviews()) {
            if (!MyReviews.isMe(r.author(), viewer)) {
                (r.state() == ReviewState.APPROVED ? approved : changes).add(r.author());
            }
        }
        if (approved.isEmpty() && changes.isEmpty()) {
            facts.add("no other reviews");
        }
        if (!approved.isEmpty()) {
            facts.add("approved by " + String.join(", ", approved));
        }
        if (!changes.isEmpty()) {
            facts.add("changes requested by " + String.join(", ", changes));
        }
        if (d.mergeable() == Mergeable.CONFLICTING) {
            facts.add("merge conflicts");
        }
        Set<String> onHold = onHoldLabels.stream().map(l -> l.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        m.pr().labels().stream().filter(l -> onHold.contains(l.toLowerCase(Locale.ROOT))).findFirst()
                .ifPresent(l -> facts.add("on hold (" + l + ")"));
        if (d.updatedAt() != null && Duration.between(d.updatedAt(), now).toDays() >= STALLED_DAYS) {
            facts.add("stalled since " + date(d.updatedAt(), now));
        }
        return facts;
    }

    /** {@code 11-17} in the current year, else {@code 2025-06-01}. */
    static String date(Instant t, Instant now) {
        return t.atZone(ZoneOffset.UTC).getYear() == now.atZone(ZoneOffset.UTC).getYear() ? SAME_YEAR.format(t)
                : OTHER_YEAR.format(t);
    }

    /** The facts as one sentence: "Review requested from you, CI green, no other reviews". */
    public static String sentence(List<String> facts) {
        String s = String.join(", ", facts);
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
