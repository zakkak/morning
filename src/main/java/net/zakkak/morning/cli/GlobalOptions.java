package net.zakkak.morning.cli;

import java.nio.file.Path;
import java.util.List;

/** Parsed global options. Nullable fields mean "not given". */
public record GlobalOptions(Path config, List<String> sections, OutputFormat format, Integer width,
        boolean noLlm, String since, boolean refresh, Integer maxLlmCalls, boolean explain) {

    /** The options of 001, everything else unset. */
    public GlobalOptions(Path config, List<String> sections, OutputFormat format, Integer width, boolean noLlm) {
        this(config, sections, format, width, noLlm, null, false, null, false);
    }
}
