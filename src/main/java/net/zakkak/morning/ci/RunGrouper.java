package net.zakkak.morning.ci;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import net.zakkak.morning.config.CiStatusSection;
import net.zakkak.morning.github.actions.WorkflowRun;

/** Window, filters, grouping and previous-run lookup (research R2, FR-001, FR-002). */
public final class RunGrouper {

    /** Pages of the branch listing searched for a previous run. */
    static final int MAX_PAGES = 5;
    private static final Set<String> IGNORED = Set.of("cancelled", "skipped");

    /**
     * @param latest    per group, the latest completed run in the window that was neither
     *                  cancelled nor skipped as a whole
     * @param cancelled groups whose runs in the window were all cancelled (or cancelled and skipped)
     */
    public record Selection(Map<GroupKey, WorkflowRun> latest, Map<GroupKey, WorkflowRun> cancelled) {
    }

    private RunGrouper() {
    }

    /** Applies the window, the fork rule and the filters, then groups (FR-001, FR-002). */
    public static Selection select(List<WorkflowRun> runs, CiStatusSection section, Instant since) {
        Map<GroupKey, List<WorkflowRun>> groups = new LinkedHashMap<>();
        runs.stream()
                .filter(WorkflowRun::completed)
                .filter(r -> r.updatedAt() != null && !r.updatedAt().isBefore(since))
                .filter(r -> section.includeForkPrs() || section.repo().equalsIgnoreCase(r.headRepo()))
                .filter(r -> Globs.anyMatch(section.branches(), r.branch()))
                .filter(r -> Globs.anyMatch(section.events(), r.event()))
                .filter(r -> Globs.anyMatch(section.workflows(), r.workflowName(), r.workflowPath()))
                .sorted(NEWEST_FIRST)
                .forEach(r -> groups.computeIfAbsent(new GroupKey(r.workflowId(), r.branch()), k -> new ArrayList<>()).add(r));
        Map<GroupKey, WorkflowRun> latest = new LinkedHashMap<>();
        Map<GroupKey, WorkflowRun> cancelled = new LinkedHashMap<>();
        groups.forEach((key, list) -> {
            list.stream().filter(r -> !IGNORED.contains(r.conclusion())).findFirst()
                    .ifPresentOrElse(r -> latest.put(key, r), () -> list.stream()
                            .filter(r -> "cancelled".equals(r.conclusion())).findFirst()
                            .ifPresent(r -> cancelled.put(key, r)));
        });
        return new Selection(latest, cancelled);
    }

    static final Comparator<WorkflowRun> NEWEST_FIRST = Comparator.comparing(WorkflowRun::createdAt,
            Comparator.nullsLast(Comparator.reverseOrder())).thenComparing(WorkflowRun::id, Comparator.reverseOrder());

    /**
     * The previous run of each given group (research R2): the newest completed run on the same
     * branch and workflow, older than the latest, that was neither cancelled nor skipped. Branch
     * listings are fetched once per branch and paged only while some group is unresolved.
     *
     * @param pages completed runs of a branch, newest first, one list per page
     */
    public static Map<GroupKey, WorkflowRun> previous(Map<GroupKey, WorkflowRun> latest,
            Function<String, Iterator<List<WorkflowRun>>> pages) {
        Map<GroupKey, WorkflowRun> found = new HashMap<>();
        Map<String, List<GroupKey>> byBranch = new LinkedHashMap<>();
        latest.keySet().forEach(k -> byBranch.computeIfAbsent(k.branch(), b -> new ArrayList<>()).add(k));
        byBranch.forEach((branch, keys) -> {
            Iterator<List<WorkflowRun>> it = pages.apply(branch);
            List<GroupKey> open = new ArrayList<>(keys);
            for (int page = 0; page < MAX_PAGES && !open.isEmpty() && it.hasNext(); page++) {
                for (WorkflowRun r : it.next()) {
                    for (Iterator<GroupKey> k = open.iterator(); k.hasNext();) {
                        GroupKey key = k.next();
                        WorkflowRun l = latest.get(key);
                        if (r.workflowId() == key.workflowId() && r.id() != l.id() && r.completed()
                                && !IGNORED.contains(r.conclusion()) && isOlder(r, l)) {
                            found.put(key, r);
                            k.remove();
                        }
                    }
                }
            }
        });
        return found;
    }

    private static boolean isOlder(WorkflowRun r, WorkflowRun latest) {
        if (r.createdAt() != null && latest.createdAt() != null && !r.createdAt().equals(latest.createdAt())) {
            return r.createdAt().isBefore(latest.createdAt());
        }
        return r.id() < latest.id();
    }
}
