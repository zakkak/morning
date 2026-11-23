package net.zakkak.morning.cli;

import java.util.concurrent.Callable;

import jakarta.inject.Inject;
import net.zakkak.morning.config.CiStatusSection;
import picocli.CommandLine.Command;
import picocli.CommandLine.ParentCommand;

/** CI status of the configured repositories (specs/002-ci-status). */
@Command(name = "ci", description = "CI status of configured repositories.")
public class CiCommand implements Callable<Integer> {

    @ParentCommand
    MorningCommand parent;

    @Inject
    SectionRunner runner;

    @Override
    public Integer call() {
        return runner.run(parent.options(), CiStatusSection.TYPE);
    }
}
