package net.zakkak.morning.prs;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.service.Result;
import dev.langchain4j.service.output.OutputParsingException;
import net.zakkak.morning.cache.CacheStore;
import net.zakkak.morning.cache.CacheStore.Kind;
import net.zakkak.morning.cache.Entries.RelatednessEntry;
import net.zakkak.morning.ci.FailureSignature;
import net.zakkak.morning.ci.JobExcerpts;
import net.zakkak.morning.ci.LogExcerpter;
import net.zakkak.morning.ci.SignatureNormaliser;
import net.zakkak.morning.config.SecretPatterns;
import net.zakkak.morning.github.actions.Job;
import net.zakkak.morning.github.gateway.ReadOnlyGitHubGateway;
import net.zakkak.morning.llm.ChangedFile;
import net.zakkak.morning.llm.LlmError;
import net.zakkak.morning.llm.LlmErrors;
import net.zakkak.morning.llm.LlmUsage;
import net.zakkak.morning.llm.PrRelatednessAnalyst;
import net.zakkak.morning.llm.PrRelatednessInput;
import net.zakkak.morning.llm.PrRelatednessVerdict;
import net.zakkak.morning.llm.PrToolScope;
import net.zakkak.morning.llm.PrTools;
import net.zakkak.morning.prs.Relatedness.State;

/**
 * US2: at most one LLM call per (PR, failure signature) among the checks the rules leave
 * {@code NOT_ANALYSED} (FR-006), cached by prompt version, model, PR, head commit and signature
 * (research R16), in the PRs' rule order (R17), with an unreadable answer kept to its own
 * signature and a provider error reported once.
 */
public final class RelatednessService {

    /** Text of non-Actions checks: title, summary and text (research R14). */
    static final int CHECK_TEXT_BYTES = 8 * 1024;
    private static final Pattern RUN_ID = Pattern.compile("/actions/runs/(\\d+)/job/");

    public record Outcome(MyPrsReport report, int calls, Optional<LlmError> error) {
    }

    /** One failing check to judge: where it is in the report. */
    private record Row(int pr, int failure) {
    }

    /** The checks of one PR that share a signature. */
    private record Group(int pr, FailureSignature signature, List<Row> rows) {
    }

    private final PrRelatednessAnalyst analyst;
    private final ReadOnlyGitHubGateway gateway;
    private final RelatednessGitHub github;
    private final CacheStore cache;
    private final Clock clock;
    private final int budget;
    private final AtomicInteger toolBudget;
    private final Optional<LlmError> prior;

    /**
     * @param gateway    for the diff tool; may be null when the analyst never calls tools (tests)
     * @param budget     LLM calls this service may make
     * @param toolBudget the run-wide tool counter
     * @param prior      an earlier LLM error of the run: no call is made after it
     */
    public RelatednessService(PrRelatednessAnalyst analyst, ReadOnlyGitHubGateway gateway, RelatednessGitHub github,
            CacheStore cache, Clock clock, int budget, AtomicInteger toolBudget, Optional<LlmError> prior) {
        this.analyst = analyst;
        this.gateway = gateway;
        this.github = github;
        this.cache = cache;
        this.clock = clock;
        this.budget = budget;
        this.toolBudget = toolBudget;
        this.prior = prior;
    }

    public Outcome resolve(MyPrsReport report) {
        int requestsBefore = github.requests();
        List<PullRequestStatus> prs = report.prs();
        List<Row> rows = new ArrayList<>();
        for (int p = 0; p < prs.size(); p++) {
            List<CheckFailure> failures = prs.get(p).failures();
            for (int f = 0; f < failures.size(); f++) {
                if (failures.get(f).failureClass() == FailureClass.NOT_ANALYSED) {
                    rows.add(new Row(p, f));
                }
            }
        }
        if (rows.isEmpty()) {
            return new Outcome(report, 0, Optional.empty());
        }

        // Signatures: Actions logs (cached by job ID, R13); other checks from their text (R14).
        Map<Row, FailureSignature> signatures = new HashMap<>();
        Map<Long, String> jobRepos = new HashMap<>();
        Map<Long, Row> byJob = new HashMap<>();
        List<Job> jobs = new ArrayList<>();
        List<String> checkIds = new ArrayList<>();
        for (Row r : rows) {
            CheckContext c = check(prs, r);
            if (c.isActionsJob()) {
                jobRepos.put(c.databaseId(), prs.get(r.pr()).pr().repo());
                byJob.put(c.databaseId(), r);
                jobs.add(new Job(c.databaseId(), runId(c.url()), c.name(), "failure", c.url()));
            } else if (c.kind() == CheckContext.Kind.CHECK_RUN && c.nodeId() != null) {
                checkIds.add(c.nodeId());
            } else if (c.kind() == CheckContext.Kind.STATUS_CONTEXT) {
                textSignature(c.description()).ifPresent(s -> signatures.put(r, s));
            }
        }
        if (!jobs.isEmpty()) {
            new JobExcerpts(id -> github.log(jobRepos.get(id), id), cache, clock).signatures(jobs)
                    .forEach((id, sig) -> sig.ifPresent(s -> signatures.put(byJob.get(id), s)));
        }
        RelatednessContext context = RelatednessContext.EMPTY;
        if (!checkIds.isEmpty()) {
            // one request for both: the files of every PR with a candidate, and the check texts
            context = github.context(prIds(prs, rows), checkIds);
            for (Row r : rows) {
                CheckContext c = check(prs, r);
                if (!c.isActionsJob() && c.nodeId() != null) {
                    textSignature(context.checkTexts().get(c.nodeId())).ifPresent(s -> signatures.put(r, s));
                }
            }
        }

        // Groups per (PR, signature), in the PRs' rule order, then check order (R17).
        Map<Row, Relatedness> verdicts = new HashMap<>();
        Map<String, Group> groups = new LinkedHashMap<>();
        for (Row r : rows) {
            FailureSignature s = signatures.get(r);
            if (s == null) {
                verdicts.put(r, Relatedness.of(State.NOT_ANALYSED_NO_LOG));
                continue;
            }
            groups.computeIfAbsent(r.pr() + "\u0000" + s.hash(), k -> new Group(r.pr(), s, new ArrayList<>())).rows().add(r);
        }

        // Cache first, so that the files are fetched only for PRs that will get a call.
        Map<Group, RelatednessEntry> hits = new HashMap<>();
        List<Group> toCall = new ArrayList<>();
        for (Group g : groups.values()) {
            cache.get(Kind.PR_RELATEDNESS, cacheKey(prs.get(g.pr()).pr(), g.signature()), RelatednessEntry.class)
                    .ifPresentOrElse(e -> hits.put(g, e), () -> toCall.add(g));
        }
        boolean stopped = prior.isPresent();
        if (!stopped && budget > 0 && !toCall.isEmpty() && checkIds.isEmpty()) {
            Set<Integer> calledPrs = toCall.stream().limit(budget).map(Group::pr).collect(Collectors.toCollection(LinkedHashSet::new));
            context = github.context(calledPrs.stream().map(p -> prs.get(p).pr().id()).toList(), List.of());
        }

        int calls = 0;
        int cached = 0;
        int skipped = 0;
        long in = 0;
        long out = 0;
        LlmError error = prior.orElse(null);
        List<String> warnings = new ArrayList<>();
        for (Group g : groups.values()) {
            RelatednessEntry hit = hits.get(g);
            if (hit != null) {
                cached++;
                put(verdicts, g, Relatedness.analysed(Relatedness.Source.CACHED, RelatednessAnswers.related(hit.related()),
                        RelatednessAnswers.confidence(hit.confidence()), hit.reason()));
                continue;
            }
            if (error != null) {
                put(verdicts, g, Relatedness.of(State.NOT_ANALYSED_LLM_ERROR));
                continue;
            }
            if (calls >= budget) {
                put(verdicts, g, Relatedness.of(State.NOT_ANALYSED_BUDGET));
                skipped += g.rows().size();
                continue;
            }
            calls++;
            PullRequestNode pr = prs.get(g.pr()).pr();
            List<ChangedFile> files = context.files().getOrDefault(pr.id(), List.of());
            PrRelatednessInput input = input(pr, files, context.fileCount().getOrDefault(pr.id(), files.size()),
                    g.rows().stream().map(r -> check(prs, r).name()).toList(), g.signature().excerpt());
            PrTools tools = new PrTools(gateway, new PrToolScope(pr.repo(), pr.number(),
                    files.stream().map(ChangedFile::path).collect(Collectors.toSet()), toolBudget));
            try {
                Result<PrRelatednessVerdict> result = analyst.analyse(input, tools);
                TokenUsage usage = result.tokenUsage();
                long i = usage == null || usage.inputTokenCount() == null ? 0 : usage.inputTokenCount();
                long o = usage == null || usage.outputTokenCount() == null ? 0 : usage.outputTokenCount();
                in += i;
                out += o;
                PrRelatednessVerdict v = result.content();
                Relatedness verdict = Relatedness.analysed(Relatedness.Source.FRESH, RelatednessAnswers.related(v == null ? null : v.related()),
                        RelatednessAnswers.confidence(v == null ? null : v.confidence()),
                        SecretPatterns.redact(RelatednessAnswers.reason(v == null ? null : v.reason())));
                String key = cacheKey(pr, g.signature());
                cache.put(Kind.PR_RELATEDNESS, key, new RelatednessEntry(key, verdict.related().name(),
                        verdict.confidence().name(), verdict.reason(), analyst.model(), i, o, clock.instant()));
                put(verdicts, g, verdict);
            } catch (OutputParsingException e) {
                put(verdicts, g, Relatedness.of(State.NOT_ANALYSED_UNREADABLE));
            } catch (RuntimeException e) {
                error = LlmErrors.classify(e);
                put(verdicts, g, Relatedness.of(State.NOT_ANALYSED_LLM_ERROR));
            }
        }
        if (skipped > 0) {
            warnings.add(skipped + (skipped == 1 ? " failure" : " failures") + " not analysed (budget " + budget + ")");
        }

        List<PullRequestStatus> updated = new ArrayList<>();
        for (int p = 0; p < prs.size(); p++) {
            PullRequestStatus s = prs.get(p);
            List<CheckFailure> failures = new ArrayList<>();
            for (int f = 0; f < s.failures().size(); f++) {
                Row r = new Row(p, f);
                CheckFailure cf = s.failures().get(f);
                failures.add(verdicts.containsKey(r) ? cf.with(signatures.get(r), verdicts.get(r)) : cf);
            }
            updated.add(new PullRequestStatus(s.pr(), s.group(), failures, s.actions()));
        }
        LlmError newError = prior.isPresent() ? null : error;
        LlmUsage usage = new LlmUsage(calls, cached, skipped, in, out, calls > 0 ? newError : null);
        MyPrsReport judged = PrSorter.resort(report.withPrs(updated))
                .withLlm(usage, github.requests() - requestsBefore, warnings);
        return new Outcome(judged, calls, Optional.ofNullable(newError));
    }

    private static void put(Map<Row, Relatedness> verdicts, Group g, Relatedness v) {
        g.rows().forEach(r -> verdicts.put(r, v));
    }

    private static CheckContext check(List<PullRequestStatus> prs, Row r) {
        return prs.get(r.pr()).failures().get(r.failure()).check();
    }

    private static List<String> prIds(List<PullRequestStatus> prs, List<Row> rows) {
        return rows.stream().map(Row::pr).distinct().map(p -> prs.get(p).pr().id()).toList();
    }

    /** Every string redacted (constitution Principle II); the excerpt also capped at 32 KB. */
    static PrRelatednessInput input(PullRequestNode pr, List<ChangedFile> files, int fileCount, List<String> checks,
            String excerpt) {
        String text = SecretPatterns.redact(excerpt == null ? "" : excerpt);
        if (text.length() > LogExcerpter.MAX_BYTES) {
            text = text.substring(0, LogExcerpter.MAX_BYTES) + "\n… (excerpt truncated)";
        }
        return new PrRelatednessInput(pr.repo(), pr.number(), SecretPatterns.redact(String.valueOf(pr.title())),
                SecretPatterns.redact(String.valueOf(pr.baseRefName())),
                files.stream().map(f -> new ChangedFile(SecretPatterns.redact(f.path()), f.additions(), f.deletions())).toList(),
                fileCount, checks.stream().map(SecretPatterns::redact).toList(), text);
    }

    /** Research R14: a non-Actions check's text, capped, hashed like a log excerpt's marker lines. */
    static Optional<FailureSignature> textSignature(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        String capped = text.length() <= CHECK_TEXT_BYTES ? text : text.substring(0, CHECK_TEXT_BYTES);
        List<String> lines = capped.lines().map(String::strip).filter(l -> !l.isEmpty()).toList();
        SignatureNormaliser.Signature s = SignatureNormaliser.of(lines);
        return Optional.of(new FailureSignature(s.hash(), capped, s.lines()));
    }

    private String cacheKey(PullRequestNode pr, FailureSignature s) {
        return SignatureNormaliser.sha256(String.join("\n", PrRelatednessAnalyst.PROMPT_VERSION, analyst.model(),
                String.valueOf(pr.repo()), String.valueOf(pr.number()), String.valueOf(pr.headRefOid()), s.hash()));
    }

    static long runId(String url) {
        if (url == null) {
            return 0;
        }
        Matcher m = RUN_ID.matcher(url);
        return m.find() ? Long.parseLong(m.group(1)) : 0;
    }
}
