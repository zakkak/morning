package net.zakkak.morning.cli;

import java.util.concurrent.Callable;

import jakarta.inject.Inject;
import net.zakkak.morning.config.ReviewCandidatesSection;
import picocli.CommandLine.Command;
import picocli.CommandLine.ParentCommand;

/** Review candidates for the configured interests (specs/003-review-candidates). */
@Command(name = "reviews", description = "Open PRs that match your review interests, ranked.")
public class ReviewsCommand implements Callable<Integer> {

    @ParentCommand
    MorningCommand parent;

    @Inject
    SectionRunner runner;

    @Override
    public Integer call() {
        return runner.run(parent.options(), ReviewCandidatesSection.TYPE);
    }
}
