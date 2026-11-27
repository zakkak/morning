package net.zakkak.morning.reviews;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import dev.langchain4j.model.output.TokenUsage;
import dev.langchain4j.service.Result;
import dev.langchain4j.service.output.OutputParsingException;
import net.zakkak.morning.cache.CacheStore;
import net.zakkak.morning.cache.CacheStore.Kind;
import net.zakkak.morning.cache.Entries.HintEntry;
import net.zakkak.morning.config.ReviewCandidatesSection;
import net.zakkak.morning.config.SecretPatterns;
import net.zakkak.morning.llm.HintComment;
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
    static final int MAX_NOTE = 120;
    static final int MAX_FAILING = 20;
    static final int MAX_COMMENTS = 8;
    static final int COMMENT_CHARS = 400;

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
            List<String> warnings = new ArrayList<>();
            List<Candidate> candidates = new ArrayList<>();
            for (int i = 0; i < report.candidates().size(); i++) {
                Candidate c = report.candidates().get(i);
                if (i >= section.explainTop()) {
                    candidates.add(c);
                    continue;
                }
                ReviewHintInput input = input(section, report, c, report.viewer());
                String key = cacheKey(input, c.details().headOid());
                Optional<HintEntry> hit = cache.get(Kind.REVIEW_HINT, key, HintEntry.class);
                if (hit.isPresent()) {
                    candidates.add(c.withHint(new Hint(Hint.State.CACHED, hit.get().note(), hit.get().confidence())));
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
                    ReviewHint h = result.content();
                    String note = oneLine(h == null ? null : h.note());
                    String confidence = confidence(h == null ? null : h.confidence());
                    cache.put(Kind.REVIEW_HINT, key, new HintEntry(key, note, confidence, analyst.model(), ti, to, clock.instant()));
                    candidates.add(c.withHint(new Hint(Hint.State.ANALYSED, note, confidence)));
                } catch (OutputParsingException e) {
                    // the provider answered, but not in the asked shape: this row only, not an LLM error (research R11)
                    candidates.add(c.withHint(Hint.UNREADABLE));
                    warnings.add("the LLM's answer for #" + c.pr().number() + " could not be read; not analysed");
                } catch (RuntimeException e) {
                    error = LlmErrors.classify(e);
                    newError = error;
                    sectionError = true;
                    candidates.add(c.withHint(Hint.LLM_ERROR));
                }
            }
            out.add(report.with(candidates, new LlmUsage(calls, cached, skipped, in, outTokens, sectionError ? error : null))
                    .withWarnings(warnings));
        }
        return new Outcome(out, Optional.ofNullable(newError));
    }

    static ReviewHintInput input(ReviewCandidatesSection section, ReviewCandidatesReport report, Candidate c, String viewer) {
        PrDetails d = c.details();
        List<String> paths = c.matchingPaths().stream().limit(MAX_PATHS).map(SecretPatterns::redact).toList();
        List<String> failing = d.failingChecks().stream().limit(MAX_FAILING).map(SecretPatterns::redact).toList();
        List<Activity> comments = d.activity().stream()
                .filter(a -> a.kind() == Activity.Kind.COMMENT && a.text() != null && !a.text().isBlank()).toList();
        List<HintComment> recent = comments.subList(Math.max(0, comments.size() - MAX_COMMENTS), comments.size()).stream()
                .map(a -> new HintComment(a.author(), a.at() == null ? null : a.at().toString().substring(0, 10),
                        cut(SecretPatterns.redact(a.text()), COMMENT_CHARS)))
                .toList();
        return new ReviewHintInput(report.repo(), c.pr().number(), SecretPatterns.redact(c.pr().title()), viewer,
                c.why(), cut(d.bodyText() == null ? "" : SecretPatterns.redact(d.bodyText()), BODY_CHARS), paths, failing,
                recent, new Interests(section.labels(), section.paths(), section.titleKeywords()));
    }

    /** Redact first, then cut: cutting first could leave half a token that the patterns no longer match. */
    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    /** LOW, MEDIUM or HIGH in any case; anything else ("", "N/A", null) is LOW. */
    static String confidence(String c) {
        String v = c == null ? "" : c.strip().toUpperCase(Locale.ROOT);
        return v.equals("MEDIUM") || v.equals("HIGH") ? v : "LOW";
    }

    /**
     * The first non-blank line, at most 120 characters. A longer line is cut after its last whole
     * sentence that fits; without one, at a word boundary, with an ellipsis.
     */
    static String oneLine(String note) {
        if (note == null) {
            return "";
        }
        String line = note.strip().lines().map(String::strip).filter(l -> !l.isEmpty()).findFirst().orElse("");
        if (line.length() <= MAX_NOTE) {
            return line;
        }
        for (int i = MAX_NOTE - 1; i > 0; i--) {
            char c = line.charAt(i);
            if ((c == '.' || c == '!' || c == '?') && Character.isWhitespace(line.charAt(i + 1))) {
                return line.substring(0, i + 1);
            }
        }
        int space = line.lastIndexOf(' ', MAX_NOTE - 1);
        return (space > 0 ? line.substring(0, space).stripTrailing() : line.substring(0, MAX_NOTE - 1)) + "…";
    }

    private String cacheKey(ReviewHintInput input, String headOid) {
        // the whole input: facts, comments and failing checks change while the head commit stays
        String text = String.join("\n", ReviewHintAnalyst.PROMPT_VERSION, analyst.model(), String.valueOf(headOid),
                String.valueOf(input));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
