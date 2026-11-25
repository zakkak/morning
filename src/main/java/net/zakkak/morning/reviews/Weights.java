package net.zakkak.morning.reviews;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import net.zakkak.morning.config.ReviewCandidatesSection;

/** The score weights of a section (research R6): the defaults, overlaid with the section's map. */
public record Weights(Map<String, Double> values) {

    public static final Map<String, Double> DEFAULTS = defaults();

    private static Map<String, Double> defaults() {
        Map<String, Double> d = new LinkedHashMap<>();
        d.put("review-requested", 4.0);
        d.put("re-review", 4.0);
        d.put("ci-green", 2.0);
        d.put("approved-awaiting-more", 1.0);
        d.put("small", 1.0);
        d.put("mergeable", 1.0);
        d.put("age", 1.0);
        d.put("on-hold", -3.0);
        if (!d.keySet().stream().toList().equals(ReviewCandidatesSection.WEIGHT_KEYS)) {
            throw new IllegalStateException("weight defaults out of sync with WEIGHT_KEYS");
        }
        return Collections.unmodifiableMap(d);
    }

    public Weights {
        values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    /** @throws IllegalArgumentException for a key outside {@code WEIGHT_KEYS} (validated earlier by ConfigLoader) */
    public static Weights of(Map<String, Double> overrides) {
        Map<String, Double> v = new LinkedHashMap<>(DEFAULTS);
        overrides.forEach((k, w) -> {
            if (!v.containsKey(k)) {
                throw new IllegalArgumentException(k);
            }
            v.put(k, w);
        });
        return new Weights(v);
    }

    public double get(String key) {
        Double w = values.get(key);
        if (w == null) {
            throw new IllegalArgumentException(key);
        }
        return w;
    }
}
