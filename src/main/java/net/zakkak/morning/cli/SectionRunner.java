package net.zakkak.morning.cli;

import java.util.concurrent.atomic.AtomicInteger;
import net.zakkak.morning.github.actions.JobLog;
import net.zakkak.morning.llm.PrRelatednessAnalyst;
import net.zakkak.morning.llm.PrToolScope;
import net.zakkak.morning.prs.RelatednessContext;
import net.zakkak.morning.prs.RelatednessGitHub;
import net.zakkak.morning.prs.RelatednessService;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import net.zakkak.morning.cache.CacheStore;
import net.zakkak.morning.cache.ResultStore;
import net.zakkak.morning.cache.StateStore;
import net.zakkak.morning.ci.CiStatusReport;
import net.zakkak.morning.ci.CiStatusRunner;
import net.zakkak.morning.ci.RootCauseService;
import net.zakkak.morning.config.CiStatusSection;
import net.zakkak.morning.config.ConfigException;
import net.zakkak.morning.config.ConfigLoader;
import net.zakkak.morning.config.MorningConfig;
import net.zakkak.morning.config.MyPrsSection;
import net.zakkak.morning.config.ReviewCandidatesSection;
import net.zakkak.morning.config.Section;
import net.zakkak.morning.config.SummarySection;
import net.zakkak.morning.github.CredentialsException;
import net.zakkak.morning.github.GitHubCredentials;
import net.zakkak.morning.github.GitHubException;
import net.zakkak.morning.github.GraphQLClientProducer;
import net.zakkak.morning.github.GraphQLQueries;
import net.zakkak.morning.github.TokenResolver;
import net.zakkak.morning.github.actions.ActionsClientProducer;
import net.zakkak.morning.github.actions.ActionsFetcher;
import net.zakkak.morning.github.gateway.ReadOnlyGitHubGateway;
import net.zakkak.morning.llm.LlmError;
import net.zakkak.morning.llm.LlmUsage;
import net.zakkak.morning.llm.ReviewHintAnalyst;
import net.zakkak.morning.llm.RootCauseAnalyst;
import net.zakkak.morning.llm.SummaryAnalyst;
import net.zakkak.morning.prs.MyPrsFetcher;
import net.zakkak.morning.prs.MyPrsReport;
import net.zakkak.morning.render.JsonRenderer;
import net.zakkak.morning.render.MarkdownRenderer;
import net.zakkak.morning.render.TerminalInfo;
import net.zakkak.morning.render.TtyRenderer;
import net.zakkak.morning.reviews.Candidate;
import net.zakkak.morning.reviews.Hint;
import net.zakkak.morning.reviews.ReviewCandidatesFetcher;
import net.zakkak.morning.reviews.ReviewCandidatesReport;
import net.zakkak.morning.reviews.ReviewCandidatesRunner;
import net.zakkak.morning.reviews.ReviewHintService;
import net.zakkak.morning.summary.RunTotal;
import net.zakkak.morning.summary.SummaryBuilder;
import net.zakkak.morning.summary.SummaryReport;
import net.zakkak.morning.summary.SummaryService;

/**
 * Loads the config, selects sections, resolves the token, then runs and renders each section.
 * Everything that can fail with exit code 2 happens before the first API call.
 */
@ApplicationScoped
public class SectionRunner {

    private static final ObjectMapper RESULT_JSON = new ObjectMapper();

    @Inject
    ConfigLoader configLoader;
    @Inject
    TokenResolver tokenResolver;
    @Inject
    GraphQLClientProducer clients;
    @Inject
    MyPrsFetcher myPrs;
    @Inject
    ReviewCandidatesFetcher reviewsFetcher;
    @Inject
    ActionsClientProducer actionsClients;
    @Inject
    Clock clock;
    @Inject
    LlmKeyCheck llmKeyCheck;
    @Inject
    RootCauseAnalyst analyst;
    @Inject
    ReviewHintAnalyst hintAnalyst;
    @Inject
    SummaryAnalyst summaryAnalyst;
    @Inject
    PrRelatednessAnalyst relatednessAnalyst;
    @ConfigProperty(name = "morning.cache-dir")
    Optional<String> cacheDir;

    PrintStream out = System.out;
    PrintStream err = System.err;

    /**
     * @param onlyType run only sections of this type (e.g. {@code my-prs}), or null for all
     */
    public int run(GlobalOptions options, String onlyType) {
        try {
            return doRun(options, onlyType);
        } catch (MorningException e) {
            err.println("morning: " + e.getMessage());
            return e.exitCode();
        }
    }

    private int doRun(GlobalOptions options, String onlyType) {
        MorningConfig config;
        try {
            config = configLoader.load(options.config());
        } catch (ConfigException e) {
            if (e.errors().isEmpty()) {
                throw new MorningException(ExitCodes.USAGE, e.getMessage());
            }
            String errors = e.errors().stream().map(Object::toString).collect(Collectors.joining("\n  "));
            throw new MorningException(ExitCodes.USAGE, "invalid configuration " + e.file() + ": " + errors);
        }

        List<Section> selected = select(config.sections(), options.sections(), onlyType);
        // The summary reads the others' saved results, so it always comes last (004 research R4).
        SummarySection summary = selected.stream().filter(SummarySection.class::isInstance).map(SummarySection.class::cast)
                .findFirst().orElse(null);
        List<Section> runnable = selected.stream().filter(s -> !(s instanceof SummarySection)).toList();
        boolean llm = !options.noLlm() && config.llm().enabled();
        int budget = options.maxLlmCalls() != null ? options.maxLlmCalls() : config.llm().maxCalls();
        llmKeyCheck.check(selected, options.noLlm(), config.llm().enabled(), budget, options.explain());

        OutputFormat format = options.format() != null ? options.format()
                : TerminalInfo.stdoutIsTerminal() ? OutputFormat.tty : OutputFormat.md;
        // Every command saves its sections' results for the summary (004 research R2), so the cache root
        // is always in use.
        Path root = CacheStore.defaultRoot(cacheDir, System::getenv);
        CacheStore cache = new CacheStore(root, options.refresh());
        ResultStore results = new ResultStore(root);
        cache.prune(clock);
        results.prune(clock);

        RunOutcome outcome = runnable.isEmpty() ? RunOutcome.NONE
                : runSections(options, runnable, format, llm, budget, root, cache, results);
        int exit = outcome.exit();
        List<LlmUsage> usage = new ArrayList<>(outcome.llm());
        if (summary != null) {
            SummaryReport report = SummaryBuilder.build(summary, config.sections(), results, clock);
            if (llm) {
                // the summary goes last, with what the rest of the run left of the budget (research R5)
                int left = Math.max(0, budget - usage.stream().mapToInt(LlmUsage::calls).sum());
                SummaryService.Outcome ranked = new SummaryService(summaryAnalyst, cache, clock, left, outcome.error())
                        .rank(report);
                report = ranked.report();
                if (ranked.error().isPresent()) {
                    err.println("morning: " + ranked.error().get().message("summary ranking"));
                    exit = Math.max(exit, ExitCodes.SECTION_FAILED);
                }
                if (report.llm() != null) {
                    usage.add(report.llm());
                }
            }
            report = report.withRunTotal(total(usage));
            out.print(render(report, format, options.width()));
            out.flush();
        } else if (onlyType == null && format != OutputFormat.json) {
            // FR-004: `all` always ends with the run's LLM total; JSON readers get it in the summary document
            out.println(total(usage).line());
            out.flush();
        }
        return exit;
    }

    static RunTotal total(List<LlmUsage> usage) {
        return new RunTotal(usage.stream().mapToInt(LlmUsage::calls).sum(), usage.stream().mapToInt(LlmUsage::cachedHits).sum(),
                usage.stream().mapToLong(LlmUsage::inputTokens).sum(), usage.stream().mapToLong(LlmUsage::outputTokens).sum());
    }

    /** What running the sections left for the summary: the exit code, LLM use, and the first LLM error. */
    record RunOutcome(int exit, List<LlmUsage> llm, Optional<LlmError> error) {
        static final RunOutcome NONE = new RunOutcome(ExitCodes.OK, List.of(), Optional.empty());
    }

    /** Runs the non-summary sections; the only part that needs the GitHub token. */
    private RunOutcome runSections(GlobalOptions options, List<Section> runnable, OutputFormat format, boolean llm,
            int budget, Path root, CacheStore cache, ResultStore results) {
        Optional<Instant> since = options.since() == null ? Optional.empty()
                : Optional.of(SinceParser.parse(options.since(), clock));
        boolean anyReviews = runnable.stream().anyMatch(ReviewCandidatesSection.class::isInstance);
        boolean hints = options.explain() && anyReviews;
        GitHubCredentials credentials;
        try {
            credentials = tokenResolver.resolve();
        } catch (CredentialsException e) {
            throw new MorningException(ExitCodes.USAGE, e.getMessage());
        }
        StateStore state = new StateStore(root);
        int exit = ExitCodes.OK;
        Optional<LlmError> llmError = Optional.empty();
        List<LlmUsage> usage = new ArrayList<>();
        try (GraphQLQueries github = clients.open(credentials)) {
            ActionsFetcher actions = null;
            Map<CiStatusSection, CiStatusReport> ci = new LinkedHashMap<>();
            Map<ReviewCandidatesSection, ReviewCandidatesReport> reviews = new LinkedHashMap<>();
            for (Section section : runnable) {
                try {
                    if (section instanceof MyPrsSection p) {
                        MyPrsReport report = myPrs.fetch(p, github);
                        if (llm) {
                            // verdicts first in the budget, before the CI root causes (research R17)
                            if (actions == null) {
                                actions = actionsClients.open(credentials);
                            }
                            int left = Math.max(0, budget - usage.stream().mapToInt(LlmUsage::calls).sum());
                            RelatednessService.Outcome judged = new RelatednessService(relatednessAnalyst,
                                    new ReadOnlyGitHubGateway(github, actions), new PrsGitHub(github, actions), cache, clock,
                                    left, new AtomicInteger(PrToolScope.CALLS_PER_ANALYSIS * left), llmError).resolve(report);
                            report = judged.report();
                            if (judged.error().isPresent()) {
                                err.println("morning: " + judged.error().get().message("relatedness verdicts"));
                                exit = ExitCodes.SECTION_FAILED;
                                llmError = judged.error();
                            }
                            if (report.llm() != null) {
                                usage.add(report.llm());
                            }
                        }
                        out.print(render(report, format, options.width()));
                        out.flush();
                        save(results, p, JsonRenderer.render(report));
                    } else if (section instanceof CiStatusSection c) {
                        if (actions == null) {
                            actions = actionsClients.open(credentials);
                        }
                        ci.put(c, new CiStatusRunner(actions, github, cache, state, clock).run(c, since));
                    } else if (section instanceof ReviewCandidatesSection r) {
                        reviews.put(r, new ReviewCandidatesRunner(reviewsFetcher, github, clock).run(r, hints && llm));
                    }
                } catch (GitHubException e) {
                    err.println("morning: section \"" + section.name() + "\": " + e.getMessage());
                    results.fail(section.name(), section.type(), e.getMessage(), clock.instant());
                    exit = ExitCodes.SECTION_FAILED;
                }
            }
            if (llm && !ci.isEmpty()) {
                ActionsFetcher fetcher = actions;
                int rootBudget = Math.max(0, budget - usage.stream().mapToInt(LlmUsage::calls).sum());
                RootCauseService.Outcome outcome = new RootCauseService(analyst, new ReadOnlyGitHubGateway(github, fetcher),
                        cache, clock, rootBudget, fetcher::knows, llmError)
                        .resolve(List.copyOf(ci.keySet()), List.copyOf(ci.values()));
                int i = 0;
                for (CiStatusSection c : List.copyOf(ci.keySet())) {
                    ci.put(c, outcome.reports().get(i++));
                }
                if (outcome.error().isPresent()) {
                    err.println("morning: " + outcome.error().get().message());
                    exit = ExitCodes.SECTION_FAILED;
                    llmError = outcome.error();
                }
            }
            if (hints && !reviews.isEmpty()) {
                List<ReviewCandidatesSection> sections = List.copyOf(reviews.keySet());
                List<ReviewCandidatesReport> reports;
                if (llm) {
                    // root causes go first; hints get what is left of the run's budget (003 research R7)
                    int left = Math.max(0, budget - usage.stream().mapToInt(LlmUsage::calls).sum()
                            - ci.values().stream().mapToInt(c -> c.llm() == null ? 0 : c.llm().calls()).sum());
                    ReviewHintService.Outcome outcome = new ReviewHintService(hintAnalyst, cache, clock, left, llmError)
                            .explain(sections, List.copyOf(reviews.values()));
                    reports = outcome.reports();
                    if (outcome.error().isPresent()) {
                        err.println("morning: " + outcome.error().get().message("hints"));
                        exit = ExitCodes.SECTION_FAILED;
                    }
                } else {
                    reports = sections.stream().map(r -> notAnalysed(r, reviews.get(r))).toList();
                }
                for (int i = 0; i < sections.size(); i++) {
                    reviews.put(sections.get(i), reports.get(i));
                }
            }
            for (Map.Entry<CiStatusSection, CiStatusReport> e : ci.entrySet()) {
                out.print(render(e.getValue(), format, options.width()));
                out.flush();
                // A section whose rows an LLM error left unanalysed keeps its old window start, so the next
                // run analyses those failures again instead of skipping past them (research R8).
                if (since.isEmpty() && !e.getValue().hasLlmErrorRows()) {
                    state.markSuccess(e.getKey().name(), e.getValue().generatedAt());
                }
                save(results, e.getKey(), JsonRenderer.render(e.getValue()));
            }
            for (Map.Entry<ReviewCandidatesSection, ReviewCandidatesReport> e : reviews.entrySet()) {
                out.print(render(e.getValue(), format, options.width()));
                out.flush();
                save(results, e.getKey(), JsonRenderer.render(e.getValue()));
            }
            ci.values().stream().map(CiStatusReport::llm).filter(u -> u != null).forEach(usage::add);
            reviews.values().stream().map(ReviewCandidatesReport::llm).filter(u -> u != null).forEach(usage::add);
        }
        return new RunOutcome(exit, usage, llmError);
    }

    /** The relatedness verdicts' GitHub access (001 research R13–R15), over the run's clients. */
    private final class PrsGitHub implements RelatednessGitHub {
        private final GraphQLQueries github;
        private final ActionsFetcher actions;

        PrsGitHub(GraphQLQueries github, ActionsFetcher actions) {
            this.github = github;
            this.actions = actions;
        }

        @Override
        public JobLog log(String repo, long jobId) {
            return actions.job(repo, jobId).isPresent() ? actions.log(jobId) : JobLog.expired(jobId);
        }

        @Override
        public RelatednessContext context(List<String> prIds, List<String> checkIds) {
            return myPrs.relatednessContext(prIds, checkIds, github);
        }

        @Override
        public int requests() {
            return github.requests() + actions.requests();
        }
    }

    /** The section's {@code --format json} document, whatever {@code --format} is (004 research R2). */
    private void save(ResultStore results, Section section, String json) {
        try {
            results.save(section.name(), section.type(), RESULT_JSON.readTree(json), clock.instant());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }


    private static String render(CiStatusReport report, OutputFormat format, Integer width) {
        return switch (format) {
            case json -> JsonRenderer.render(report);
            case md -> MarkdownRenderer.render(report);
            case tty -> TtyRenderer.render(report, TerminalInfo.width(width), TerminalInfo.stdoutIsTerminal(),
                    TerminalInfo.colour());
        };
    }

    /** {@code --explain} without the LLM: the top rows say "not analysed" (constitution V). */
    private static ReviewCandidatesReport notAnalysed(ReviewCandidatesSection section, ReviewCandidatesReport report) {
        List<Candidate> rows = new ArrayList<>();
        for (int i = 0; i < report.candidates().size(); i++) {
            Candidate c = report.candidates().get(i);
            rows.add(i < section.explainTop() ? c.withHint(Hint.NOT_ANALYSED) : c);
        }
        return report.with(rows, null);
    }

    private static String render(SummaryReport report, OutputFormat format, Integer width) {
        return switch (format) {
            case json -> JsonRenderer.render(report);
            case md -> MarkdownRenderer.render(report);
            case tty -> TtyRenderer.render(report, TerminalInfo.width(width), TerminalInfo.stdoutIsTerminal(),
                    TerminalInfo.colour());
        };
    }

    private static String render(ReviewCandidatesReport report, OutputFormat format, Integer width) {
        return switch (format) {
            case json -> JsonRenderer.render(report);
            case md -> MarkdownRenderer.render(report);
            case tty -> TtyRenderer.render(report, TerminalInfo.width(width), TerminalInfo.stdoutIsTerminal(),
                    TerminalInfo.colour());
        };
    }

    private static String render(MyPrsReport report, OutputFormat format, Integer width) {
        return switch (format) {
            case json -> JsonRenderer.render(report);
            case md -> MarkdownRenderer.render(report);
            case tty -> TtyRenderer.render(report, TerminalInfo.width(width), TerminalInfo.stdoutIsTerminal(),
                    TerminalInfo.colour());
        };
    }

    static List<Section> select(List<Section> sections, List<String> names, String onlyType) {
        List<Section> selected = new ArrayList<>();
        if (names.isEmpty()) {
            selected.addAll(sections);
        } else {
            for (String name : names) {
                Section match = sections.stream().filter(s -> s.name().equals(name)).findFirst()
                        .orElseThrow(() -> new MorningException(ExitCodes.USAGE, "no section named \"" + name
                                + "\"; configured: " + sections.stream().map(s -> "\"" + s.name() + "\"")
                                        .collect(Collectors.joining(", "))));
                if (onlyType != null && !match.type().equals(onlyType)) {
                    throw new MorningException(ExitCodes.USAGE, "section \"" + name + "\" is a " + match.type()
                            + " section, not " + onlyType);
                }
                if (!selected.contains(match)) {
                    selected.add(match);
                }
            }
        }
        if (onlyType != null) {
            selected.removeIf(s -> !s.type().equals(onlyType));
            if (selected.isEmpty()) {
                throw new MorningException(ExitCodes.USAGE, "no " + onlyType + " section configured");
            }
        }
        return selected;
    }
}
