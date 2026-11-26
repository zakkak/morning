package net.zakkak.morning.summary;

import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;

import net.zakkak.morning.cache.ResultStore;
import net.zakkak.morning.cache.SavedResult;
import net.zakkak.morning.config.CiStatusSection;
import net.zakkak.morning.config.MyPrsSection;
import net.zakkak.morning.config.ReviewCandidatesSection;
import net.zakkak.morning.config.Section;
import net.zakkak.morning.config.SummarySection;
import net.zakkak.morning.config.SummarySection.Category;

/**
 * US1 (research R3): the rule-based to-do list, from the latest saved result of each configured
 * section. Pure: no GitHub, no LLM.
 */
public final class SummaryBuilder {

    /** The default order (spec 004 US1). */
    public static final List<Category> DEFAULT_ORDER = List.of(Category.CHANGES_REQUESTED, Category.MY_CI_FAILURES,
            Category.NEW_CI_FAILURES, Category.NEEDS_OWNER, Category.REVIEWS);
    /** Review candidates per section in the summary; the rest are counted. */
    public static final int REVIEWS_PER_SECTION = 5;
    static final int MAX_CHECK_NAMES = 3;
    private static final Set<String> UNRELATED = Set.of("UNRELATED_FAILS_ON_BASE", "UNRELATED_FAILS_ON_OTHER_PRS");

    private SummaryBuilder() {
    }

    /** {@code order}, then the categories it omits, in default order (scenario 3). */
    static List<Category> order(SummarySection summary) {
        Set<Category> out = new LinkedHashSet<>(summary.order() == null ? List.of() : summary.order());
        out.addAll(DEFAULT_ORDER);
        return List.copyOf(out);
    }

    public static SummaryReport build(SummarySection summary, List<Section> configured, ResultStore results, Clock clock) {
        Map<Category, List<Item>> byCategory = new EnumMap<>(Category.class);
        DEFAULT_ORDER.forEach(c -> byCategory.put(c, new ArrayList<>()));
        List<Source> sources = new ArrayList<>();
        Map<String, Integer> more = new LinkedHashMap<>();
        for (Section s : configured) {
            if (s instanceof SummarySection) {
                continue;
            }
            Optional<SavedResult> saved = results.load(s.name());
            sources.add(new Source(s.name(), s.type(), saved.map(SavedResult::savedAt).orElse(null),
                    saved.map(SavedResult::lastError).orElse(null)));
            JsonNode doc = saved.map(SavedResult::document).orElse(null);
            if (doc == null) {
                continue;
            }
            if (s instanceof MyPrsSection) {
                myPrs(s.name(), doc, byCategory);
            } else if (s instanceof CiStatusSection) {
                ci(s.name(), doc, byCategory);
            } else if (s instanceof ReviewCandidatesSection) {
                int left = reviews(s.name(), doc, byCategory.get(Category.REVIEWS));
                if (left > 0) {
                    more.put(s.name(), left);
                }
            }
        }
        List<Item> items = new ArrayList<>();
        for (Category c : order(summary)) {
            for (Item i : byCategory.get(c)) {
                items.add(i.withId("i" + (items.size() + 1)));
            }
        }
        return new SummaryReport(summary.name(), clock.instant(), sources, items, more, List.of(), List.of(), null, null,
                RunTotal.NONE, List.of());
    }

    private static void myPrs(String section, JsonNode doc, Map<Category, List<Item>> out) {
        for (JsonNode pr : doc.path("prs")) {
            String ref = pr.path("repo").asText() + "#" + pr.path("number").asInt();
            switch (pr.path("group").asText()) {
                case "CHANGES_REQUESTED" -> out.get(Category.CHANGES_REQUESTED).add(new Item(null, Category.CHANGES_REQUESTED,
                        section, ref, text(pr, "url"), text(pr, "title"), "CHANGES_REQUESTED", "changes requested"));
                case "CI_FAILURE" -> {
                    List<String> checks = new ArrayList<>();
                    for (JsonNode f : pr.path("failures")) {
                        if (!unrelated(f)) {
                            checks.add(f.path("check").asText());
                        }
                    }
                    out.get(Category.MY_CI_FAILURES).add(new Item(null, Category.MY_CI_FAILURES, section, ref, text(pr, "url"),
                            text(pr, "title"), "CI_FAILURE", "failing: " + names(checks)));
                }
                default -> {
                    // not a to-do
                }
            }
        }
    }

    /** 001 research R19: a rule says unrelated, or the saved verdict is "not related" with high confidence. */
    static boolean unrelated(JsonNode failure) {
        JsonNode v = failure.path("verdict");
        return UNRELATED.contains(failure.path("class").asText())
                || "NOT_RELATED".equals(v.path("related").asText()) && "HIGH".equals(v.path("confidence").asText());
    }

    private static void ci(String section, JsonNode doc, Map<Category, List<Item>> out) {
        List<Item> fresh = new ArrayList<>();
        List<Item> different = new ArrayList<>();
        Map<String, Item> owners = new LinkedHashMap<>();
        for (JsonNode g : doc.path("groups")) {
            String where = g.path("workflow").asText() + " / " + g.path("branch").asText();
            for (JsonNode f : g.path("failures")) {
                JsonNode job = f.path("jobs").path(0);
                String jobName = job.path("name").asText() + (f.path("jobs").size() > 1 ? " (+" + (f.path("jobs").size() - 1) + ")" : "");
                String novelty = f.path("novelty").asText();
                if (novelty.equals("NEW") || novelty.equals("SEEN_BEFORE_DIFFERENT")) {
                    String label = novelty.equals("NEW") ? "new" : "different failure";
                    (novelty.equals("NEW") ? fresh : different).add(new Item(null, Category.NEW_CI_FAILURES, section, where,
                            text(job, "url"), jobName, novelty, where + ": " + jobName + " (" + label + ")"));
                }
                for (JsonNode t : f.path("tracked")) {
                    for (JsonNode k : t.path("knownIssues")) {
                        if (k.path("status").asText().equals("NEEDS_OWNER")) {
                            owners.putIfAbsent(k.path("ref").asText(), new Item(null, Category.NEEDS_OWNER, section,
                                    k.path("ref").asText(), text(k, "url"), text(k, "title"), "NEEDS_OWNER",
                                    "needs an owner; tracked for " + jobName));
                        }
                    }
                }
            }
        }
        out.get(Category.NEW_CI_FAILURES).addAll(fresh);
        out.get(Category.NEW_CI_FAILURES).addAll(different);
        out.get(Category.NEEDS_OWNER).addAll(owners.values());
    }

    /** @return how many candidates were left out */
    private static int reviews(String section, JsonNode doc, List<Item> out) {
        String repo = doc.path("repo").asText();
        JsonNode candidates = doc.path("candidates");
        for (int i = 0; i < Math.min(REVIEWS_PER_SECTION, candidates.size()); i++) {
            JsonNode c = candidates.get(i);
            List<String> why = new ArrayList<>();
            c.path("why").forEach(w -> why.add(w.asText()));
            out.add(new Item(null, Category.REVIEWS, section, repo + "#" + c.path("number").asInt(), text(c, "url"),
                    text(c, "title"), String.format(Locale.ROOT, "score %.1f", c.path("score").asDouble()),
                    String.join(", ", why)));
        }
        return Math.max(0, candidates.size() - REVIEWS_PER_SECTION);
    }

    static String names(List<String> checks) {
        if (checks.isEmpty()) {
            return "none";
        }
        String shown = String.join(", ", checks.subList(0, Math.min(MAX_CHECK_NAMES, checks.size())));
        return checks.size() > MAX_CHECK_NAMES ? shown + " (+" + (checks.size() - MAX_CHECK_NAMES) + ")" : shown;
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.path(field);
        return v.isNull() || v.isMissingNode() ? null : v.asText();
    }
}
