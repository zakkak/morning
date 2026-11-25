package net.zakkak.morning.cli;

import java.util.concurrent.Callable;

import jakarta.inject.Inject;
import net.zakkak.morning.config.SummarySection;
import picocli.CommandLine.Command;
import picocli.CommandLine.ParentCommand;

/** The prioritised to-do list from the latest saved results; no GitHub request (specs/004-daily-summary). */
@Command(name = "summary", description = "The prioritised to-do list from the latest saved results.")
public class SummaryCommand implements Callable<Integer> {

    @ParentCommand
    MorningCommand parent;

    @Inject
    SectionRunner runner;

    @Override
    public Integer call() {
        return runner.run(parent.options(), SummarySection.TYPE);
    }
}
