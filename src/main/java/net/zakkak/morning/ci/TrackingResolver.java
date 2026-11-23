package net.zakkak.morning.ci;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.zakkak.morning.cache.CacheStore;
import net.zakkak.morning.cache.CacheStore.Kind;
import net.zakkak.morning.cache.Entries.InputsEntry;
import net.zakkak.morning.config.CiStatusSection;
import net.zakkak.morning.config.TrackedIssueKey;
import net.zakkak.morning.github.actions.Job;
import net.zakkak.morning.github.actions.JobLog;

/**
 * The {@code workflow-inputs} strategy (FR-003, ADR-0009, research R4), ported from graalvm/mandrel's
 * issue updater: tracking-issue numbers are read from the inputs the workflow logs, in the log of
 * the inputs job under the failed job's prefix, else in the failed job's own log.
 */
public final class TrackingResolver {

    private static final Pattern REPO = Pattern.compile("[A-Za-z0-9-]{1,39}/[A-Za-z0-9._-]{1,100}");
    private static final Pattern NUMBER = Pattern.compile("\\d{1,9}");

    private final CiActions actions;
    private final CacheStore cache;
    private final Clock clock;

    public TrackingResolver(CiActions actions, CacheStore cache, Clock clock) {
        this.actions = actions;
        this.cache = cache;
        this.clock = clock;
    }

    /** The tracking issues of each row of the group, in configuration order. */
    public RunGroup resolve(CiStatusSection section, RunGroup group) {
        CiStatusSection.Tracking t = section.tracking();
        if (t.strategy() != CiStatusSection.Strategy.WORKFLOW_INPUTS) {
            return group;
        }
        return group.mapFailures(f -> f.withTracked(issues(section, group.jobs(), f).stream()
                .map(r -> new TrackedIssue(r, List.of())).toList()));
    }

    List<IssueRef> issues(CiStatusSection section, List<Job> runJobs, JobFailure f) {
        CiStatusSection.Tracking t = section.tracking();
        Job job = f.first();
        List<TrackedIssueKey> entries = t.issues().stream()
                .filter(e -> e.jobs().isEmpty() || e.jobs().stream().anyMatch(job.name()::contains)).toList();
        if (entries.isEmpty()) {
            return List.of();
        }
        Set<String> wanted = new LinkedHashSet<>();
        entries.forEach(e -> {
            wanted.add(e.key());
            if (e.repoKey() != null) {
                wanted.add(e.repoKey());
            }
        });
        Map<String, String> values = new HashMap<>();
        if (t.inputsJob() != null) {
            runJobs.stream().filter(j -> j.name().startsWith(f.prefix()) && j.name().contains(t.inputsJob())).findFirst()
                    .ifPresent(j -> values.putAll(inputs(j, wanted)));
        }
        if (!values.keySet().containsAll(entries.stream().map(TrackedIssueKey::key).toList())) {
            inputs(job, wanted).forEach(values::putIfAbsent);
        }
        List<IssueRef> out = new ArrayList<>();
        for (TrackedIssueKey e : entries) {
            String number = values.get(e.key());
            if (number == null || !NUMBER.matcher(number).matches()) {
                continue;
            }
            String repo = e.repo() != null ? e.repo()
                    : Optional.ofNullable(e.repoKey()).map(values::get).filter(r -> REPO.matcher(r).matches()).orElse(section.repo());
            IssueRef ref = new IssueRef(repo, Integer.parseInt(number));
            if (!out.contains(ref)) {
                out.add(ref);
            }
        }
        return out;
    }

    /** The {@code key: value} lines of a job's log, for the wanted keys; cached by job ID. */
    Map<String, String> inputs(Job job, Set<String> wanted) {
        Optional<InputsEntry> cached = cache.get(Kind.INPUTS, String.valueOf(job.id()), InputsEntry.class);
        if (cached.isPresent() && cached.get().values().keySet().containsAll(wanted)) {
            return cached.get().values();
        }
        JobLog log = actions.log(job.id());
        Map<String, String> found = new HashMap<>(cached.map(InputsEntry::values).orElse(Map.of()));
        log.text().ifPresent(text -> found.putAll(parse(text, wanted)));
        if (log.status() == JobLog.LogStatus.OK) {
            cache.put(Kind.INPUTS, String.valueOf(job.id()), new InputsEntry(job.id(), found, clock.instant()));
        }
        return found;
    }

    /** First value of each wanted key, from lines like {@code   issue-number: 898}. */
    static Map<String, String> parse(String log, Set<String> wanted) {
        Map<String, String> out = new HashMap<>();
        List<Map.Entry<String, Pattern>> patterns = wanted.stream()
                .map(k -> Map.entry(k, Pattern.compile("(?<![\\w-])" + Pattern.quote(k) + ": (\\S+)\\s*$"))).toList();
        for (String raw : log.lines().toList()) {
            String line = LogExcerpter.clean(raw);
            for (Map.Entry<String, Pattern> p : patterns) {
                if (!out.containsKey(p.getKey())) {
                    Matcher m = p.getValue().matcher(line);
                    if (m.find()) {
                        out.put(p.getKey(), m.group(1));
                    }
                }
            }
            if (out.size() == patterns.size()) {
                break;
            }
        }
        return out;
    }
}
