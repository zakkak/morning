package net.zakkak.morning.llm;

import java.util.List;

import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * What the relatedness call sees (001 contracts/llm.md): compact, redacted, no credentials, no PR
 * body or comments.
 *
 * <p>Registered for reflection with everything reachable from it, because JSON reading or
 * writing starts here; a new type outside this graph needs the same annotation (ADR-0011).
 *
 * @param changedFiles     at most 100 changed files
 * @param changedFileCount {@code PullRequest.changedFiles}, which may be more than 100
 * @param checks           the names of the checks that share this failure signature
 * @param excerpt          the log excerpt or the check's text, at most 32 KB, redacted
 */
@RegisterForReflection(registerFullHierarchy = true)
public record PrRelatednessInput(String repo, int number, String title, String baseRef, List<ChangedFile> changedFiles,
        int changedFileCount, List<String> checks, String excerpt) {
    public PrRelatednessInput {
        changedFiles = List.copyOf(changedFiles);
        checks = List.copyOf(checks);
    }
}
