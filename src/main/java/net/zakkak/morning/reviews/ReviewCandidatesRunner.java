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

    /**
     * @param explain fetch what the {@code --explain} call reads (body, comments, failing checks) for
     *        the top {@code explain-top} rows, in one more request (research R10)
     */
    public ReviewCandidatesReport run(ReviewCandidatesSection section, boolean explain) {
        int before = github.requests();
        Scan scan = fetcher.scan(section, github);
        List<String> warnings = new ArrayList<>();
        if (scan.total() > ReviewCandidatesFetcher.SEARCH_LIMIT) {
            warnings.add("more than 1,000 open PRs: only the oldest 1,000 were scanned");
        }
        InterestMatcher matcher = new InterestMatcher(section);
        List<Match> matches = scan.prs().stream().map(pr -> matcher.match(pr, scan.viewer()))
                .flatMap(Optional::stream).toList();
        Map<String, PrDetails> details = byId(matches.isEmpty() ? List.of()
                : fetcher.details(matches.stream().map(m -> m.pr().id()).toList(), false, github));
        Scorer scorer = new Scorer(Weights.of(section.weights()), section.onHoldLabels(), clock);
        List<Candidate> candidates = new ArrayList<>();
        List<Blocked> blocked = new ArrayList<>();
        for (Match m : matches) {
            PrDetails d = details.get(m.pr().id());
            if (d == null) {
                // closed or deleted between the scan and the details request
                continue;
            }
            MyReviews.Verdict v = MyReviews.apply(m, d, scan.viewer());
            if (v.hidden()) {
                blocked.add(new Blocked(m.pr().number(), m.pr().title(), m.pr().url(), v.blocked()));
                continue;
            }
            List<String> why = WhyFacts.of(m, d, v, scan.viewer(), section.onHoldLabels(), clock.instant());
            candidates.add(scorer.candidate(m, d, v, why));
        }
        candidates.sort(Scorer.ORDER);
        if (explain && !candidates.isEmpty()) {
            int top = Math.min(section.explainTop(), candidates.size());
            Map<String, PrDetails> full = byId(fetcher.details(
                    candidates.subList(0, top).stream().map(c -> c.pr().id()).toList(), true, github));
            for (int i = 0; i < top; i++) {
                Candidate c = candidates.get(i);
                PrDetails d = full.get(c.pr().id());
                if (d != null) {
                    candidates.set(i, c.withDetails(d));
                }
            }
        }
        return new ReviewCandidatesReport(section.name(), section.repo(), scan.viewer(), clock.instant(), scan.prs().size(), candidates,
                blocked, null, github.requests() - before, warnings);
    }

    private static Map<String, PrDetails> byId(List<PrDetails> details) {
        return details.stream().collect(Collectors.toMap(PrDetails::id, Function.identity(), (a, b) -> a));
    }
}
