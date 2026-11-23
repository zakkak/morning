package net.zakkak.morning.ci;

import java.io.IOException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongPredicate;

import javax.net.ssl.SSLException;

import dev.langchain4j.exception.AuthenticationException;
import dev.langchain4j.exception.HttpException;
import dev.langchain4j.exception.TimeoutException;
import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.service.Result;
import net.zakkak.morning.cache.CacheStore;
import net.zakkak.morning.cache.CacheStore.Kind;
import net.zakkak.morning.cache.Entries.VerdictEntry;
import net.zakkak.morning.config.CiStatusSection;
import net.zakkak.morning.config.SecretPatterns;
import net.zakkak.morning.github.gateway.ReadOnlyGitHubGateway;
import net.zakkak.morning.llm.CandidateIssue;
import net.zakkak.morning.llm.CiRootCauseInput;
import net.zakkak.morning.llm.CiRootCauseVerdict;
import net.zakkak.morning.llm.CiTools;
import net.zakkak.morning.llm.RootCauseAnalyst;
import net.zakkak.morning.llm.ToolScope;

/**
 * US3: at most one LLM call per unmatched signature (FR-006), cached by signature, prompt version
 * and model (SC-001, research R9), in budget order across all sections of the run (FR-006a), with
 * LLM failures classified and reported once (FR-006c).
 */
public final class RootCauseService {

    /** One row of a section: where it is, for ordering and for writing back. */
    private record Row(int section, int group, int failure, JobFailure f) {
    }

    public record Outcome(List<CiStatusReport> reports, Optional<LlmError> error) {
    }

    private final RootCauseAnalyst analyst;
    private final ReadOnlyGitHubGateway gateway;
    private final CacheStore cache;
    private final Clock clock;
    private final int budget;
    private final LongPredicate jobs;

    public RootCauseService(RootCauseAnalyst analyst, ReadOnlyGitHubGateway gateway, CacheStore cache, Clock clock, int budget,
            LongPredicate jobs) {
        this.analyst = analyst;
        this.gateway = gateway;
        this.cache = cache;
        this.clock = clock;
        this.budget = budget;
        this.jobs = jobs;
    }

    static int priority(Novelty n) {
        return switch (n) {
            case NEW -> 0;
            case SEEN_BEFORE_DIFFERENT -> 1;
            case SEEN_BEFORE -> 2;
        };
    }

    /** @param sections the ci sections of the run, in config order, with their reports */
    public Outcome resolve(List<CiStatusSection> sections, List<CiStatusReport> reports) {
        // Rows needing a root cause, grouped by signature; the best row of a signature decides its order.
        Map<String, List<Row>> bySignature = new LinkedHashMap<>();
        for (int s = 0; s < reports.size(); s++) {
            List<RunGroup> groups = reports.get(s).groups();
            for (int g = 0; g < groups.size(); g++) {
                List<JobFailure> failed = groups.get(g).failed();
                for (int f = 0; f < failed.size(); f++) {
                    JobFailure jf = failed.get(f);
                    if (jf.signature().isPresent() && jf.rootCause().state() == RootCause.State.NOT_ANALYSED) {
                        bySignature.computeIfAbsent(jf.signature().get().hash(), k -> new ArrayList<>()).add(new Row(s, g, f, jf));
                    }
                }
            }
        }
        Comparator<Row> order = Comparator.<Row> comparingInt(r -> priority(r.f().novelty())).thenComparingInt(Row::section)
                .thenComparingInt(Row::group).thenComparingInt(Row::failure);
        List<String> queue = new ArrayList<>(bySignature.keySet());
        queue.sort(Comparator.comparing(h -> bySignature.get(h).stream().min(order).orElseThrow(), order));

        Map<String, RootCause> results = new HashMap<>();
        int[] calls = new int[reports.size()];
        int[] cached = new int[reports.size()];
        int[] skipped = new int[reports.size()];
        long[] in = new long[reports.size()];
        long[] out = new long[reports.size()];
        List<List<String>> warnings = new ArrayList<>();
        reports.forEach(r -> warnings.add(new ArrayList<>()));
        AtomicInteger toolBudget = new AtomicInteger(ToolScope.CALLS_PER_ANALYSIS * budget);
        LlmError error = null;
        int used = 0;
        for (String hash : queue) {
            List<Row> rows = bySignature.get(hash);
            Row first = rows.stream().min(order).orElseThrow();
            String key = cacheKey(hash);
            Optional<VerdictEntry> hit = cache.get(Kind.CI_ROOT_CAUSE, key, VerdictEntry.class);
            if (hit.isPresent()) {
                VerdictEntry v = hit.get();
                RootCause.Source source = rows.stream().allMatch(r -> r.f().novelty() == Novelty.SEEN_BEFORE)
                        ? RootCause.Source.MATCHED_PREVIOUS : RootCause.Source.CACHED;
                results.put(hash, new RootCause(RootCause.State.ANALYSED, source, v.matchedIssue(), v.rootCause(), v.confidence()));
                rows.stream().map(Row::section).distinct().forEach(s -> cached[s]++);
                continue;
            }
            if (error != null) {
                results.put(hash, RootCause.of(RootCause.State.NOT_ANALYSED_LLM_ERROR));
                continue;
            }
            if (used >= budget) {
                results.put(hash, RootCause.of(RootCause.State.NOT_ANALYSED_BUDGET));
                rows.forEach(r -> skipped[r.section()]++);
                continue;
            }
            used++;
            CiStatusSection section = sections.get(first.section());
            RunGroup group = reports.get(first.section()).groups().get(first.group());
            List<CandidateIssue> candidates = candidates(rows, reports);
            CiRootCauseInput input = new CiRootCauseInput(section.repo(), group.workflowName(), group.key().branch(),
                    rows.stream().flatMap(r -> r.f().jobs().stream()).map(j -> j.name()).distinct().toList(),
                    rows.stream().flatMap(r -> r.f().jobs().stream()).map(j -> j.id()).distinct().toList(),
                    SecretPatterns.redact(first.f().signature().get().excerpt()), candidates);
            Set<String> repos = new LinkedHashSet<>();
            repos.add(section.repo());
            repos.addAll(section.relatedRepos());
            CiTools tools = new CiTools(gateway, new ToolScope(repos, jobs, toolBudget));
            calls[first.section()]++;
            try {
                Result<CiRootCauseVerdict> result = analyst.analyse(input, tools);
                TokenUsage usage = result.tokenUsage();
                long i = usage == null || usage.inputTokenCount() == null ? 0 : usage.inputTokenCount();
                long o = usage == null || usage.outputTokenCount() == null ? 0 : usage.outputTokenCount();
                in[first.section()] += i;
                out[first.section()] += o;
                CiRootCauseVerdict v = result.content();
                String matched = validMatch(v.matchedIssue(), candidates, warnings.get(first.section()));
                String text = threeSentences(v.rootCause());
                String confidence = v.confidence() == null ? "LOW" : v.confidence().name();
                cache.put(Kind.CI_ROOT_CAUSE, key, new VerdictEntry(key, matched, text, confidence, analyst.model(), i, o, clock.instant()));
                results.put(hash, new RootCause(RootCause.State.ANALYSED, RootCause.Source.FRESH, matched, text, confidence));
            } catch (RuntimeException e) {
                error = classify(e);
                results.put(hash, RootCause.of(RootCause.State.NOT_ANALYSED_LLM_ERROR));
            }
        }

        List<CiStatusReport> updated = new ArrayList<>();
        for (int s = 0; s < reports.size(); s++) {
            CiStatusReport r = reports.get(s);
            CiStatusReport mapped = r.mapGroups(g -> g.mapFailures(f -> f.signature().map(sig -> results.get(sig.hash()))
                    .map(f::withRootCause).orElse(f)));
            if (skipped[s] > 0) {
                warnings.get(s).add(skipped[s] + " failures not analysed (budget " + budget + ")");
            }
            LlmUsage usage = new LlmUsage(calls[s], cached[s], skipped[s], in[s], out[s], calls[s] > 0 ? error : null);
            updated.add(mapped.withLlm(usage).withWarnings(warnings.get(s), 0));
        }
        return new Outcome(updated, Optional.ofNullable(error));
    }

    private String cacheKey(String signatureHash) {
        return SignatureNormaliser.sha256(signatureHash + "\n" + RootCauseAnalyst.PROMPT_VERSION + "\n" + analyst.model());
    }

    private static List<CandidateIssue> candidates(List<Row> rows, List<CiStatusReport> reports) {
        Map<String, CandidateIssue> out = new LinkedHashMap<>();
        for (Row r : rows) {
            for (TrackedIssue t : r.f().tracked()) {
                for (KnownIssue k : t.knownIssues()) {
                    out.putIfAbsent(k.ref().toString().toLowerCase(Locale.ROOT),
                            new CandidateIssue(k.ref().toString(), SecretPatterns.redact(k.title()), k.status().label()));
                }
            }
        }
        return List.copyOf(out.values());
    }

    static String validMatch(String matched, List<CandidateIssue> candidates, List<String> warnings) {
        if (matched == null || matched.isBlank() || matched.equalsIgnoreCase("null")) {
            return null;
        }
        for (CandidateIssue c : candidates) {
            if (c.ref().equalsIgnoreCase(matched.strip())) {
                return c.ref();
            }
        }
        warnings.add("the LLM matched " + SecretPatterns.redact(matched.strip()) + ", which is not a candidate; ignored");
        return null;
    }

    static String threeSentences(String text) {
        if (text == null) {
            return "";
        }
        String[] sentences = text.strip().split("(?<=[.!?])\\s+");
        return sentences.length <= 3 ? text.strip() : String.join(" ", List.of(sentences).subList(0, 3));
    }

    /** FR-006c. Only statuses and exception types are kept: never request or response bodies. */
    static LlmError classify(Throwable e) {
        Integer status = null;
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof AuthenticationException) {
                return new LlmError(LlmError.Kind.KEY_REJECTED, "HTTP 401");
            }
            if (t instanceof HttpException h) {
                status = h.statusCode();
                break;
            }
            Integer s = statusOf(t);
            if (s != null) {
                status = s;
                break;
            }
            if (t instanceof ConnectException || t instanceof UnknownHostException || t instanceof SSLException
                    || t instanceof TimeoutException
                    || t instanceof java.util.concurrent.TimeoutException || t instanceof java.net.SocketTimeoutException
                    || t instanceof java.nio.channels.UnresolvedAddressException
                    || isVertxConnectionFailure(t)) {
                return new LlmError(LlmError.Kind.UNREACHABLE, describe(t));
            }
        }
        if (status != null && (status == 401 || status == 403)) {
            return new LlmError(LlmError.Kind.KEY_REJECTED, "HTTP " + status);
        }
        if (status != null) {
            return new LlmError(LlmError.Kind.REQUEST_FAILED, "HTTP " + status);
        }
        return new LlmError(LlmError.Kind.REQUEST_FAILED, e.getClass().getSimpleName());
    }

    /** The HTTP status of a JAX-RS client exception, read reflectively to avoid a compile dependency. */
    private static Integer statusOf(Throwable t) {
        try {
            Object response = t.getClass().getMethod("getResponse").invoke(t);
            if (response != null) {
                return (Integer) response.getClass().getMethod("getStatus").invoke(response);
            }
        } catch (ReflectiveOperationException | ClassCastException ignored) {
            // not a JAX-RS exception
        }
        return null;
    }

    private static boolean isVertxConnectionFailure(Throwable t) {
        String name = t.getClass().getName();
        return name.equals("io.vertx.core.impl.NoStackTraceThrowable") && String.valueOf(t.getMessage()).contains("onnection")
                || name.endsWith("ConnectTimeoutException") || name.endsWith("AnnotatedConnectException");
    }

    private static String describe(Throwable t) {
        String m = t.getMessage();
        String base = t.getClass().getSimpleName();
        return m == null || m.isBlank() ? base : base + ": " + SecretPatterns.redact(m.lines().findFirst().orElse(""));
    }
}
