package net.zakkak.morning.cli;

import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * The records and enums Jackson reads or writes: the config, the cache and saved results, the LLM
 * inputs and outputs, and the summary. A native image keeps reflection data only for registered
 * classes; without this, the first nested config record failed to parse. Names, not class literals,
 * because some are package-private. {@code NativeReflectionTest} keeps the list complete.
 */
@RegisterForReflection(classNames = {
        "net.zakkak.morning.cache.CacheStore$Kind",
        "net.zakkak.morning.cache.Entries$ExcerptEntry",
        "net.zakkak.morning.cache.Entries$HintEntry",
        "net.zakkak.morning.cache.Entries$InputsEntry",
        "net.zakkak.morning.cache.Entries$RankedEntry",
        "net.zakkak.morning.cache.Entries$RelatednessEntry",
        "net.zakkak.morning.cache.Entries$Sighting",
        "net.zakkak.morning.cache.Entries$SignatureEntry",
        "net.zakkak.morning.cache.Entries$SummaryEntry",
        "net.zakkak.morning.cache.Entries$VerdictEntry",
        "net.zakkak.morning.cache.LastError",
        "net.zakkak.morning.cache.SavedResult",
        "net.zakkak.morning.config.CiStatusSection",
        "net.zakkak.morning.config.CiStatusSection$Strategy",
        "net.zakkak.morning.config.CiStatusSection$Tracking",
        "net.zakkak.morning.config.ConfigError",
        "net.zakkak.morning.config.ConfigFile",
        "net.zakkak.morning.config.LlmSettings",
        "net.zakkak.morning.config.MorningConfig",
        "net.zakkak.morning.config.MyPrsSection",
        "net.zakkak.morning.config.ReviewCandidatesSection",
        "net.zakkak.morning.config.SummarySection",
        "net.zakkak.morning.config.SummarySection$Category",
        "net.zakkak.morning.config.TrackedIssueKey",
        "net.zakkak.morning.llm.CandidateIssue",
        "net.zakkak.morning.llm.ChangedFile",
        "net.zakkak.morning.llm.CiRootCauseInput",
        "net.zakkak.morning.llm.CiRootCauseVerdict",
        "net.zakkak.morning.llm.CiRootCauseVerdict$Confidence",
        "net.zakkak.morning.llm.HintComment",
        "net.zakkak.morning.llm.Interests",
        "net.zakkak.morning.llm.LlmError",
        "net.zakkak.morning.llm.LlmError$Kind",
        "net.zakkak.morning.llm.LlmUsage",
        "net.zakkak.morning.llm.PrRelatednessInput",
        "net.zakkak.morning.llm.PrRelatednessVerdict",
        "net.zakkak.morning.llm.ReviewHint",
        "net.zakkak.morning.llm.ReviewHintInput",
        "net.zakkak.morning.llm.SummaryInput",
        "net.zakkak.morning.llm.SummaryInputItem",
        "net.zakkak.morning.llm.SummaryVerdict",
        "net.zakkak.morning.llm.SummaryVerdictItem",
        "net.zakkak.morning.summary.Item",
        "net.zakkak.morning.summary.Ranked",
        "net.zakkak.morning.summary.RunTotal",
        "net.zakkak.morning.summary.Source",
        "net.zakkak.morning.summary.SummaryReport",
        "net.zakkak.morning.summary.SummaryService$Outcome" })
final class NativeReflection {

    private NativeReflection() {
    }
}
