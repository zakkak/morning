package net.zakkak.morning.ci;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Attaches known issues to every row's tracking issues, with one request of each kind (SC-002). */
final class KnownIssues {

    record Result(List<RunGroup> groups, List<String> warnings) {
    }

    private final KnownIssueFetcher fetcher;

    KnownIssues(KnownIssueFetcher fetcher) {
        this.fetcher = fetcher;
    }

    Result attach(List<RunGroup> groups) {
        Set<IssueRef> trackingRefs = new TreeSet<>();
        groups.forEach(g -> g.failed().forEach(f -> f.tracked().forEach(t -> trackingRefs.add(t.ref()))));
        if (trackingRefs.isEmpty()) {
            return new Result(groups, List.of());
        }
        List<String> warnings = new ArrayList<>();
        Map<IssueRef, KnownIssueFetcher.Tracking> tracking = fetcher.tracking(List.copyOf(trackingRefs));
        Map<IssueRef, List<IssueRef>> refsByTracking = new java.util.HashMap<>();
        Set<IssueRef> all = new TreeSet<>();
        tracking.forEach((ref, t) -> {
            ReferenceExtractor.Result r = ReferenceExtractor.extract(t.comments(), t.totalComments(), t.reopenedAt(), ref, trackingRefs);
            refsByTracking.put(ref, r.refs());
            all.addAll(r.refs());
            if (r.warning() != null) {
                warnings.add(r.warning());
            }
        });
        Map<IssueRef, KnownIssue> status = all.isEmpty() ? Map.of() : fetcher.status(List.copyOf(all));
        warnings.addAll(fetcher.warnings());
        List<RunGroup> out = groups.stream().map(g -> g.mapFailures(f -> f.withTracked(f.tracked().stream()
                .map(t -> t.withKnownIssues(refsByTracking.getOrDefault(t.ref(), List.of()).stream()
                        .map(status::get).filter(java.util.Objects::nonNull).toList()))
                .toList()))).toList();
        return new Result(out, List.copyOf(new LinkedHashSet<>(warnings)));
    }
}
