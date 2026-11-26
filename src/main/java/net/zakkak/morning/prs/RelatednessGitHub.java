package net.zakkak.morning.prs;

import java.util.List;

import net.zakkak.morning.github.actions.JobLog;

/**
 * What the relatedness verdicts need from GitHub (research R13–R15); implemented over
 * {@code ActionsFetcher} and {@code MyPrsFetcher} in the CLI, faked in tests.
 */
public interface RelatednessGitHub {

    /** The log of an Actions job of {@code repo}, looked up by ID first; expired when the job is gone. */
    JobLog log(String repo, long jobId);

    /** One {@code pr-relatedness.graphql} request; none when both lists are empty. */
    RelatednessContext context(List<String> prIds, List<String> checkIds);

    /** GitHub requests made so far (GraphQL and REST), for the report's {@code apiRequests}. */
    int requests();
}
