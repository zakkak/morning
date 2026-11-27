package net.zakkak.morning.config;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.quarkus.runtime.annotations.RegisterForReflection;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * PRs in one repository that match the user's review interests (specs/003-review-candidates,
 * contracts/config.md). Path globs are git-style (research R3).
 *
 * <p>Registered for reflection with everything reachable from it, because JSON reading or
 * writing starts here; a new type outside this graph needs the same annotation (ADR-0011).
 */
@RegisterForReflection(registerFullHierarchy = true)
public record ReviewCandidatesSection(
        String name,
        @NotNull @Pattern(regexp = Patterns.REPO, message = "must be owner/name") String repo,
        List<String> labels,
        List<String> paths,
        List<String> titleKeywords,
        Map<String, Double> weights,
        List<String> onHoldLabels,
        @Min(value = 1, message = "must be between 1 and 20") @Max(value = 20, message = "must be between 1 and 20") Integer explainTop,
        List<@Pattern(regexp = Patterns.REPO, message = "must be owner/name") String> relatedRepos)
        implements Section {

    public static final String TYPE = "review-candidates";

    /** The weight names a section may override, in display order (research R6). */
    public static final List<String> WEIGHT_KEYS = List.of("review-requested", "re-review", "ci-green",
            "approved-awaiting-more", "small", "mergeable", "age", "on-hold");

    public static final int DEFAULT_EXPLAIN_TOP = 5;

    public ReviewCandidatesSection {
        name = name == null ? TYPE + " " + repo : name;
        labels = labels == null ? List.of() : List.copyOf(labels);
        paths = paths == null ? List.of() : List.copyOf(paths);
        titleKeywords = titleKeywords == null ? List.of() : List.copyOf(titleKeywords);
        // not Map.copyOf: a null value ("age: ~") must reach validation, not throw here
        weights = weights == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(weights));
        onHoldLabels = onHoldLabels == null ? List.of() : List.copyOf(onHoldLabels);
        explainTop = explainTop == null ? DEFAULT_EXPLAIN_TOP : explainTop;
        relatedRepos = relatedRepos == null ? List.of() : List.copyOf(relatedRepos);
    }

    @Override
    public String type() {
        return TYPE;
    }
}
