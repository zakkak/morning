package net.zakkak.morning.prs;

import net.zakkak.morning.ci.FailureSignature;

/**
 * @param evidence  why the class was chosen, e.g. "failed on base 1a2b3c4 (2026-11-12)", or null
 * @param signature the failure's signature (US2), only when the LLM is in use and a log or text exists
 * @param verdict   the LLM's relatedness verdict (US2); {@link Relatedness#NOT_ANALYSED} otherwise
 */
public record CheckFailure(CheckContext check, FailureClass failureClass, String evidence, FailureSignature signature,
        Relatedness verdict) {

    public CheckFailure {
        verdict = verdict == null ? Relatedness.NOT_ANALYSED : verdict;
    }

    public CheckFailure(CheckContext check, FailureClass failureClass, String evidence) {
        this(check, failureClass, evidence, null, Relatedness.NOT_ANALYSED);
    }

    /** Research R19: a rule says unrelated, or the LLM says "not related" with high confidence. */
    public boolean unrelated() {
        return failureClass.unrelated() || verdict.confidentlyUnrelated();
    }

    public CheckFailure with(FailureSignature signature, Relatedness verdict) {
        return new CheckFailure(check, failureClass, evidence, signature, verdict);
    }
}
