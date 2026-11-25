package net.zakkak.morning.summary;

import net.zakkak.morning.config.SummarySection.Category;

/**
 * One to-do (research R3), taken from a saved section result.
 *
 * @param id {@code i1}, {@code i2}, … in rule order; the only handle the LLM gets back
 * @param ref what to show first, for example {@code quarkusio/quarkus#58610} or {@code Nightly / default}
 * @param state a short state, for example {@code CHANGES_REQUESTED} or {@code NEW}
 * @param reason one line from the source section
 */
public record Item(String id, Category category, String section, String ref, String url, String title, String state,
        String reason) {

    Item withId(String newId) {
        return new Item(newId, category, section, ref, url, title, state, reason);
    }
}
