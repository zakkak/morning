package net.zakkak.morning.reviews;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.service.Result;
import net.zakkak.morning.cache.CacheStore;
import net.zakkak.morning.cache.CacheStore.Kind;
import net.zakkak.morning.cache.Entries.HintEntry;
import net.zakkak.morning.config.ReviewCandidatesSection;
import net.zakkak.morning.config.SecretPatterns;
import net.zakkak.morning.llm.Interests;
import net.zakkak.morning.llm.LlmError;
import net.zakkak.morning.llm.LlmErrors;
import net.zakkak.morning.llm.LlmUsage;
import net.zakkak.morning.llm.ReviewHint;
import net.zakkak.morning.llm.ReviewHintAnalyst;
import net.zakkak.morning.llm.ReviewHintInput;

/**
 * US2 ({@code --explain}, research R7): one {@code fast} call for each of a section's top
 * {@code explain-top} rows, cached by PR head commit and inputs, within the run's remaining
 * budget. The first LLM failure is classified and reported once; no further calls are made.
 */
public final class ReviewHintService {

    static final int BODY_CHARS = 2048;
    static final int MAX_PATHS = 30;
    static final int MAX_NOTE = 160;

    public record Outcome(List<ReviewCandidatesReport> reports, Optional<LlmError> error) {
    }

    private final ReviewHintAnalyst analyst;
    private final CacheStore cache;
    private final Clock clock;
    private final int budget;
    private final Optional<LlmError> prior;

    /**
     * @param budget the calls left for hints after the run's root causes
     * @param prior an LLM error earlier in the run: no hint call is made, and every hint shows the error
     */
    public ReviewHintService(ReviewHintAnalyst analyst, CacheStore cache, Clock clock, int budget, Optional<LlmError> prior) {
        this.analyst = analyst;
        this.cache = cache;
        this.clock = clock;
        this.budget = budget;
        this.prior = prior;
    }

    /** @param sections the run's review-candidates sections, in config order, with their reports */
    public Outcome explain(List<ReviewCandidatesSection> sections, List<ReviewCandidatesReport> reports) {
        LlmError error = prior.orElse(null);
        LlmError newError = null;
        int used = 0;
        List<ReviewCandidatesReport> out = new ArrayList<>();
        for (int s = 0; s < reports.size(); s++) {
            ReviewCandidatesSection section = sections.get(s);
            ReviewCandidatesReport report = reports.get(s);
            int calls = 0;
            int cached = 0;
            int skipped = 0;
            long in = 0;
            long outTokens = 0;
            boolean sectionError = false;
            List<Candidate> candidates = new ArrayList<>();
            for (int i = 0; i < report.candidates().size(); i++) {
                Candidate c = report.candidates().get(i);
                if (i >= section.explainTop()) {
                    candidates.add(c);
                    continue;
                }
                ReviewHintInput input = input(section, report, c);
                String key = cacheKey(input, c.details().headOid());
                Optional<HintEntry> hit = cache.get(Kind.REVIEW_HINT, key, HintEntry.class);
                if (hit.isPresent()) {
                    candidates.add(c.withHint(new Hint(Hint.State.CACHED, hit.get().note())));
                    cached++;
                    continue;
                }
                if (error != null) {
                    candidates.add(c.withHint(Hint.LLM_ERROR));
                    sectionError = true;
                    continue;
                }
                if (used >= budget) {
                    candidates.add(c.withHint(Hint.BUDGET));
                    skipped++;
                    continue;
                }
                used++;
                calls++;
                try {
                    Result<ReviewHint> result = analyst.hint(input);
                    TokenUsage usage = result.tokenUsage();
                    long ti = usage == null || usage.inputTokenCount() == null ? 0 : usage.inputTokenCount();
                    long to = usage == null || usage.outputTokenCount() == null ? 0 : usage.outputTokenCount();
                    in += ti;
                    outTokens += to;
                    String note = oneLine(result.content() == null ? null : result.content().note());
                    cache.put(Kind.REVIEW_HINT, key, new HintEntry(key, note, analyst.model(), ti, to, clock.instant()));
                    candidates.add(c.withHint(new Hint(Hint.State.ANALYSED, note)));
                } catch (RuntimeException e) {
                    error = LlmErrors.classify(e);
                    newError = error;
                    sectionError = true;
                    candidates.add(c.withHint(Hint.LLM_ERROR));
                }
            }
            out.add(report.with(candidates, new LlmUsage(calls, cached, skipped, in, outTokens, sectionError ? error : null)));
        }
        return new Outcome(out, Optional.ofNullable(newError));
    }

    static ReviewHintInput input(ReviewCandidatesSection section, ReviewCandidatesReport report, Candidate c) {
        String body = c.details().bodyText() == null ? "" : SecretPatterns.redact(c.details().bodyText());
        if (body.length() > BODY_CHARS) {
            body = body.substring(0, BODY_CHARS);
        }
        List<String> paths = c.matchingPaths().stream().limit(MAX_PATHS).map(SecretPatterns::redact).toList();
        return new ReviewHintInput(report.repo(), c.pr().number(), SecretPatterns.redact(c.pr().title()), body,
                c.reasons().stream().map(Reason::label).map(SecretPatterns::redact).toList(), paths,
                new Interests(section.labels(), section.paths(), section.titleKeywords()));
    }

    /** The first non-blank line, at most 160 characters. */
    static String oneLine(String note) {
        if (note == null) {
            return "";
        }
        String line = note.strip().lines().map(String::strip).filter(l -> !l.isEmpty()).findFirst().orElse("");
        return line.length() <= MAX_NOTE ? line : line.substring(0, MAX_NOTE);
    }

    private String cacheKey(ReviewHintInput input, String headOid) {
        String text = String.join("\n", ReviewHintAnalyst.PROMPT_VERSION, analyst.model(),
                input.repo() + "#" + input.number(), String.valueOf(headOid),
                String.valueOf(input.interests()), input.bodyExcerpt());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
