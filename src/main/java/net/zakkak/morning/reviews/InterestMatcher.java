package net.zakkak.morning.reviews;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import net.zakkak.morning.config.ReviewCandidatesSection;

/**
 * Research R4: is a scanned PR relevant to a section, and why. Built once per section, so the
 * globs are compiled once.
 */
public final class InterestMatcher {

    /** One page of {@code files}: above this, paths are not matched (clarified 2026-11-24). */
    public static final int MAX_FILES = 100;

    private final List<String> labels;
    private final List<PathGlob> globs;
    private final List<String> keywords;

    public InterestMatcher(ReviewCandidatesSection section) {
        this.labels = section.labels();
        this.globs = section.paths().stream().map(PathGlob::compile).toList();
        this.keywords = section.titleKeywords();
    }

    public Optional<Match> match(ScannedPr pr, String viewer) {
        List<Reason> reasons = new ArrayList<>();
        if (pr.requestedUsers().stream().anyMatch(u -> u.equalsIgnoreCase(viewer))) {
            reasons.add(Reason.REVIEW_REQUESTED);
        }
        for (String label : labels) {
            if (pr.labels().stream().anyMatch(l -> l.equalsIgnoreCase(label))) {
                reasons.add(new Reason(Reason.Kind.LABEL, label));
            }
        }
        boolean tooBig = pr.changedFiles() > MAX_FILES;
        List<String> matchingPaths = new ArrayList<>();
        if (!tooBig) {
            PathGlob first = null;
            for (PathGlob g : globs) {
                boolean any = false;
                for (String p : pr.paths()) {
                    if (g.matches(p)) {
                        any = true;
                        if (!matchingPaths.contains(p)) {
                            matchingPaths.add(p);
                        }
                    }
                }
                if (any && first == null) {
                    first = g;
                }
            }
            if (first != null) {
                reasons.add(new Reason(Reason.Kind.PATH, first.glob()));
            }
        }
        String title = pr.title().toLowerCase(Locale.ROOT);
        for (String k : keywords) {
            if (title.contains(k.toLowerCase(Locale.ROOT))) {
                reasons.add(new Reason(Reason.Kind.KEYWORD, k));
            }
        }
        return reasons.isEmpty() ? Optional.empty() : Optional.of(new Match(pr, reasons, matchingPaths, tooBig));
    }
}
