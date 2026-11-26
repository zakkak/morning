package net.zakkak.morning.cli;

import java.util.List;
import java.util.function.Predicate;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import jakarta.enterprise.context.ApplicationScoped;
import net.zakkak.morning.config.CiStatusSection;
import net.zakkak.morning.config.MyPrsSection;
import net.zakkak.morning.config.ReviewCandidatesSection;
import net.zakkak.morning.config.SummarySection;
import net.zakkak.morning.config.Section;

/**
 * FR-006b: when the run would use the LLM and no key is set, stop before any API call. Only the
 * <em>presence</em> of the environment variable is checked; its value is never read (ArchUnit
 * confines {@code System.getenv()} to this class). {@code morning.llm.key-env} names the variable,
 * so tests can point it elsewhere.
 */
@ApplicationScoped
public class LlmKeyCheck {

    static final String KEY_ENV = "QUARKUS_LANGCHAIN4J_ANTHROPIC_API_KEY";

    @ConfigProperty(name = "morning.llm.key-env", defaultValue = KEY_ENV)
    String keyEnv;

    Predicate<String> present = name -> System.getenv().containsKey(name);

    /**
     * True if the LLM would be used in this run (FR-006b): by a ci-status section, by a
     * review-candidates section with {@code --explain} (003 research R7), by a summary (004 R5), or
     * by a my-prs section's relatedness verdicts (001 research R18).
     */
    static boolean needed(List<Section> sections, boolean noLlm, boolean enabled, int budget, boolean explain) {
        return !noLlm && enabled && budget > 0 && sections.stream().anyMatch(
                s -> s instanceof CiStatusSection || s instanceof SummarySection || s instanceof MyPrsSection
                        || explain && s instanceof ReviewCandidatesSection);
    }

    public void check(List<Section> sections, boolean noLlm, boolean enabled, int budget) {
        check(sections, noLlm, enabled, budget, false);
    }

    public void check(List<Section> sections, boolean noLlm, boolean enabled, int budget, boolean explain) {
        if (needed(sections, noLlm, enabled, budget, explain) && !present.test(keyEnv)) {
            throw new MorningException(ExitCodes.USAGE,
                    "LLM API key not found. Set " + KEY_ENV + ", or pass --no-llm.");
        }
    }
}
