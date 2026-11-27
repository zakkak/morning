package net.zakkak.morning.config;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * A prioritised summary over the other sections' findings. Parsed now; feature 004.
 *
 * <p>Registered for reflection with everything reachable from it, because JSON reading or
 * writing starts here; a new type outside this graph needs the same annotation (ADR-0011).
 */
@RegisterForReflection(registerFullHierarchy = true)
public record SummarySection(String name, List<Category> order) implements Section {

    public static final String TYPE = "summary";

    public SummarySection {
        name = name == null ? TYPE : name;
    }

    @Override
    public String type() {
        return TYPE;
    }

    public enum Category {
        @JsonProperty("changes-requested")
        CHANGES_REQUESTED,
        @JsonProperty("my-ci-failures")
        MY_CI_FAILURES,
        @JsonProperty("new-ci-failures")
        NEW_CI_FAILURES,
        @JsonProperty("needs-owner")
        NEEDS_OWNER,
        @JsonProperty("reviews")
        REVIEWS
    }
}
