package net.zakkak.morning.config;

import java.util.List;

import io.quarkus.runtime.annotations.RegisterForReflection;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * One repository's Actions CI (ADR-0005, specs/002-ci-status).
 *
 * <p>Registered for reflection with everything reachable from it, because JSON reading or
 * writing starts here; a new type outside this graph needs the same annotation (ADR-0011).
 */
@RegisterForReflection(registerFullHierarchy = true)
public record CiStatusSection(
        String name,
        @NotNull @Pattern(regexp = Patterns.REPO, message = "must be owner/name") String repo,
        List<String> branches,
        List<String> workflows,
        List<String> events,
        Boolean includeForkPrs,
        @Valid Tracking tracking,
        List<@Pattern(regexp = Patterns.REPO, message = "must be owner/name") String> relatedRepos)
        implements Section {

    public static final String TYPE = "ci-status";

    public CiStatusSection {
        name = name == null ? TYPE + " " + repo : name;
        branches = branches == null ? List.of() : List.copyOf(branches);
        workflows = workflows == null ? List.of() : List.copyOf(workflows);
        events = events == null ? List.of() : List.copyOf(events);
        includeForkPrs = includeForkPrs != null && includeForkPrs;
        tracking = tracking == null ? Tracking.NONE : tracking;
        relatedRepos = relatedRepos == null ? List.of() : List.copyOf(relatedRepos);
    }

    @Override
    public String type() {
        return TYPE;
    }

    /**
     * How failing jobs are mapped to long-lived tracking issues (ADR-0009).
     *
     * @param inputsJob substring naming the job whose log prints the inputs; if absent, or not
     *                  found under the failed job's prefix, the failed job's own log is read
     */
    public record Tracking(@NotNull Strategy strategy, String inputsJob, List<@Valid TrackedIssueKey> issues) {

        public static final Tracking NONE = new Tracking(Strategy.NONE, null, null);

        public Tracking {
            issues = issues == null ? null : List.copyOf(issues);
        }
    }

    public enum Strategy {
        @com.fasterxml.jackson.annotation.JsonProperty("none")
        NONE,
        @com.fasterxml.jackson.annotation.JsonProperty("workflow-inputs")
        WORKFLOW_INPUTS
    }
}
