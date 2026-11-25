package net.zakkak.morning.cli;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import io.quarkus.picocli.runtime.annotations.TopCommand;
import jakarta.inject.Inject;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.ScopeType;

/**
 * The top command. Global options are inherited by every subcommand, so they can be given
 * before or after the subcommand name. They are setters so that the value always lands on
 * this instance, wherever it was matched.
 */
@TopCommand
@Command(name = "morning", mixinStandardHelpOptions = true, versionProvider = VersionProvider.class,
        description = "A deterministic daily developer routine on GitHub.",
        subcommands = { AllCommand.class, PrsCommand.class, CiCommand.class, ReviewsCommand.class, SummaryCommand.class })
public class MorningCommand implements Callable<Integer> {

    private Path config;
    private final List<String> sections = new ArrayList<>();
    private OutputFormat format;
    private Integer width;
    private boolean noLlm;
    private String since;
    private boolean refresh;
    private Integer maxLlmCalls;
    private boolean explain;

    @Inject
    AllCommand all;

    @Option(names = "--config", paramLabel = "<path>", scope = ScopeType.INHERIT,
            description = "Routine configuration. Default: $XDG_CONFIG_HOME/morning/config.yaml, else ~/.config/morning/config.yaml")
    void setConfig(Path config) {
        this.config = config;
    }

    @Option(names = "--section", paramLabel = "<name>", scope = ScopeType.INHERIT,
            description = "Run only the named section; repeatable.")
    void addSection(List<String> names) {
        sections.addAll(names);
    }

    @Option(names = "--format", paramLabel = "tty|md|json", scope = ScopeType.INHERIT,
            description = "Output format. Default: tty when stdout is a terminal, else md.")
    void setFormat(OutputFormat format) {
        this.format = format;
    }

    @Option(names = "--width", paramLabel = "<n>", scope = ScopeType.INHERIT,
            description = "Table width. Default: $COLUMNS, then the terminal size, then 120.")
    void setWidth(int width) {
        this.width = width;
    }

    @Option(names = "--no-llm", scope = ScopeType.INHERIT,
            description = "Skip all LLM calls; LLM columns show \"not analysed\".")
    void setNoLlm(boolean noLlm) {
        this.noLlm = noLlm;
    }

    @Option(names = "--since", paramLabel = "<time>", scope = ScopeType.INHERIT,
            description = "ci only: window start, as an ISO-8601 time, a date, or 24h/3d. Default: the section's last successful run, else 24h ago.")
    void setSince(String since) {
        this.since = since;
    }

    @Option(names = "--refresh", scope = ScopeType.INHERIT,
            description = "Ignore cached log excerpts, inputs, signatures and LLM verdicts.")
    void setRefresh(boolean refresh) {
        this.refresh = refresh;
    }

    @Option(names = "--max-llm-calls", paramLabel = "<n>", scope = ScopeType.INHERIT,
            description = "LLM call budget for the whole run. Default: llm.max-calls in the config, else 15.")
    void setMaxLlmCalls(int maxLlmCalls) {
        if (maxLlmCalls < 0) {
            throw new picocli.CommandLine.ParameterException(new picocli.CommandLine(this),
                    "--max-llm-calls must be 0 or more");
        }
        this.maxLlmCalls = maxLlmCalls;
    }

    @Option(names = "--explain", scope = ScopeType.INHERIT,
            description = "reviews only: a one-line LLM summary of what each section's top explain-top PRs do, with their priority.")
    void setExplain(boolean explain) {
        this.explain = explain;
    }

    public GlobalOptions options() {
        return new GlobalOptions(config, List.copyOf(sections), format, width, noLlm, since, refresh, maxLlmCalls, explain);
    }

    @Override
    public Integer call() {
        all.parent = this;
        return all.call();
    }
}
