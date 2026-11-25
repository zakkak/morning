package net.zakkak.morning.reviews;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import net.zakkak.morning.config.ReviewCandidatesSection;
import net.zakkak.morning.github.GraphQLQueries;

/** One {@code review-candidates} section: scan, match, details, my reviews, score and sort (plan.md). */
public final class ReviewCandidatesRunner {

    private final ReviewCandidatesFetcher fetcher;
    private final GraphQLQueries github;
    private final Clock clock;

    public ReviewCandidatesRunner(ReviewCandidatesFetcher fetcher, GraphQLQueries github, Clock clock) {
        this.fetcher = fetcher;
        this.github = github;
        this.clock = clock;
    }

    /** @param withBody fetch PR bodies, for {@code --explain} with the LLM in use (research R7) */
    public ReviewCandidatesReport run(ReviewCandidatesSection section, boolean withBody) {
        int before = github.requests();
        Scan scan = fetcher.scan(section, github);
        List<String> warnings = new ArrayList<>();
        if (scan.total() > ReviewCandidatesFetcher.SEARCH_LIMIT) {
            warnings.add("more than 1,000 open PRs: only the oldest 1,000 were scanned");
        }
        InterestMatcher matcher = new InterestMatcher(section);
        List<Match> matches = scan.prs().stream().map(pr -> matcher.match(pr, scan.viewer()))
                .flatMap(Optional::stream).toList();
        Map<String, PrDetails> details = matches.isEmpty() ? Map.of()
                : fetcher.details(matches.stream().map(m -> m.pr().id()).toList(), withBody, github).stream()
                        .collect(Collectors.toMap(PrDetails::id, Function.identity(), (a, b) -> a));
        Scorer scorer = new Scorer(Weights.of(section.weights()), section.onHoldLabels(), clock);
        List<Candidate> candidates = new ArrayList<>();
        int hidden = 0;
        for (Match m : matches) {
            PrDetails d = details.get(m.pr().id());
            if (d == null) {
                // closed or deleted between the scan and the details request
                continue;
            }
            MyReviews.Verdict v = MyReviews.apply(m, d, scan.viewer());
            if (v.hidden()) {
                hidden++;
                continue;
            }
            candidates.add(scorer.candidate(m, d, v));
        }
        candidates.sort(Scorer.ORDER);
        return new ReviewCandidatesReport(section.name(), section.repo(), clock.instant(), scan.prs().size(), candidates,
                hidden, null, github.requests() - before, warnings);
    }
}
