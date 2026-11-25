package net.zakkak.morning.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.validation.Validator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.quarkus.test.junit.QuarkusTest;

/** Spec 001, US3. */
@QuarkusTest
class ConfigLoaderTest {

    @Inject
    ConfigLoader loader;
    @Inject
    Validator validator;

    private static Path fixture(String name) {
        return Path.of("src/test/resources/config", name);
    }

    @Test
    void exampleConfigParses() {
        MorningConfig config = loader.load(Path.of("examples/zakkak.yaml"));
        assertEquals(4, config.sections().size());
        MyPrsSection prs = assertInstanceOf(MyPrsSection.class, config.sections().get(0));
        assertEquals("My PRs", prs.name());
        CiStatusSection ci = assertInstanceOf(CiStatusSection.class, config.sections().get(1));
        assertEquals("graalvm/mandrel", ci.repo());
        assertEquals(CiStatusSection.Strategy.WORKFLOW_INPUTS, ci.tracking().strategy());
        assertEquals(List.of("oracle/graal", "Karm/mandrel-integration-tests"), ci.relatedRepos());
        assertEquals("Resolve Version and Generate Matrix", ci.tracking().inputsJob());
        assertEquals(2, ci.tracking().issues().size());
        assertEquals("issue-repo", ci.tracking().issues().get(0).repoKey());
        assertEquals("Karm/mandrel-integration-tests", ci.tracking().issues().get(1).repo());
        assertEquals(List.of("Q Mandrel IT"), ci.tracking().issues().get(1).jobs());
        assertInstanceOf(ReviewCandidatesSection.class, config.sections().get(2));
        assertEquals("summary", config.sections().get(3).name());
        assertEquals(15, config.llm().maxCalls());
        assertTrue(config.llm().enabled());
    }

    @Test
    void minimalConfigGetsDefaults() {
        MorningConfig config = loader.load(fixture("valid-minimal.yaml"));
        MyPrsSection prs = (MyPrsSection) config.sections().get(0);
        assertEquals("my-prs", prs.name());
        assertEquals(List.of(), prs.includeOrgs());
        assertEquals(LlmSettings.DEFAULT, config.llm());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "unknown-type.yaml   | morning.sections[1].type         | unknown section type \"weather\"",
            "missing-type.yaml   | morning.sections[0].type         | missing",
            "unknown-key.yaml    | morning.sections[0].include-org  | unknown key; expected one of: exclude-orgs, include-orgs, name",
            "missing-repo.yaml   | morning.sections[1].repo         | must not be null",
            "overlap.yaml        | morning.sections[0].exclude-orgs | must not overlap: beta",
            "bad-org.yaml        | morning.sections[0].include-orgs[1] | must be a GitHub login",
            "secret.yaml         | morning.sections[0].name         | looks like a secret",
            "duplicate-name.yaml | morning.sections[1].name         | duplicate section name \"my-prs\"",
            "empty-sections.yaml | morning.sections                 | must not be empty",
            "bad-enum.yaml       | morning.sections[0].order[1]     | expected one of: changes-requested, my-ci-failures",
            "not-yaml.yaml       | ''                               | not valid YAML at line",
            "ci-bad-issue-keys.yaml | morning.sections[0].tracking.issue-keys | replaced by \"issues\"",
            "ci-bad-issues-missing.yaml | morning.sections[0].tracking.issues | required for strategy workflow-inputs",
            "ci-bad-issues-for-none.yaml | morning.sections[0].tracking.issues | not allowed for strategy none",
            "ci-bad-repo-and-repo-key.yaml | morning.sections[0].tracking.issues[0] | repo and repo-key are mutually exclusive",
            "ci-bad-key.yaml | morning.sections[0].tracking.issues[0].key | must be an input name",
            "ci-bad-related-repo.yaml | morning.sections[0].related-repos[0] | must be owner/name",
            "reviews-bad-no-interests.yaml | morning.sections[0] | section has no interests",
            "reviews-bad-weight-key.yaml | morning.sections[0].weights.ci-gren | unknown weight; expected one of: review-requested, re-review, ci-green, approved-awaiting-more, small, mergeable, age, on-hold",
            "reviews-bad-weight-value.yaml | morning.sections[0].weights.age | must be a finite number",
            "reviews-bad-explain-top.yaml | morning.sections[0].explain-top | must be between 1 and 20",
            "reviews-bad-glob.yaml | morning.sections[0].paths[1] | invalid glob",
            "reviews-bad-keyword.yaml | morning.sections[0].title-keywords[1] | must not be blank",
    })
    void invalidConfigNamesThePath(String file, String path, String message) {
        ConfigException e = assertThrows(ConfigException.class, () -> loader.load(fixture(file)));
        ConfigError first = e.errors().get(0);
        assertEquals(path, first.path(), e.getMessage());
        assertTrue(first.message().contains(message), first.message());
    }

    @Test
    void reviewSectionParses() {
        ReviewCandidatesSection r = (ReviewCandidatesSection) loader.load(fixture("reviews-e2e.yaml")).sections().get(0);
        assertEquals(5, r.explainTop());
        assertEquals(7, r.paths().size());
        assertEquals(List.of("mandrel"), r.titleKeywords());
        assertEquals(Map.of(), r.weights());
        ReviewCandidatesSection w = (ReviewCandidatesSection) loader.load(fixture("reviews-weights.yaml")).sections().get(0);
        assertEquals(2, w.explainTop());
        assertEquals(Map.of("ci-green", 10.0, "on-hold", -5.0), w.weights());
        ReviewCandidatesSection example = (ReviewCandidatesSection) loader.load(Path.of("examples/zakkak.yaml")).sections()
                .stream().filter(ReviewCandidatesSection.class::isInstance).findFirst().orElseThrow();
        assertEquals(5, example.explainTop());
    }

    @Test
    void ciSectionParses() {
        CiStatusSection ci = (CiStatusSection) loader.load(fixture("ci-valid.yaml")).sections().get(0);
        assertEquals("Example CI", ci.name());
        assertEquals(List.of("main", "release/*"), ci.branches());
        assertTrue(ci.includeForkPrs());
        assertEquals(List.of("IT", "build"), ci.tracking().issues().get(0).jobs());
        assertEquals(List.of(), ci.tracking().issues().get(1).jobs());
    }

    @Test
    void ciSectionDefaults() {
        CiStatusSection ci = new CiStatusSection(null, "a/b", null, null, null, null, null, null);
        assertEquals("ci-status a/b", ci.name());
        assertEquals(CiStatusSection.Strategy.NONE, ci.tracking().strategy());
        assertFalse(ci.includeForkPrs());
        assertEquals(List.of(), ci.relatedRepos());
    }

    @Test
    void secretValueIsNeverEchoed() {
        ConfigException e = assertThrows(ConfigException.class, () -> loader.load(fixture("secret.yaml")));
        assertFalse(e.getMessage().contains("ghp_"), e.getMessage());
    }

    @Test
    void missingFileExplainsWhatToDo() {
        ConfigException e = assertThrows(ConfigException.class, () -> loader.load(fixture("nope.yaml")));
        assertTrue(e.getMessage().startsWith("no configuration found at "), e.getMessage());
        assertTrue(e.getMessage().contains("examples/"), e.getMessage());
    }

    @Test
    void defaultPathHonoursXdgConfigHome() {
        assertEquals(Path.of("/x/morning/config.yaml"),
                new ConfigLoader(validator, Map.of("XDG_CONFIG_HOME", "/x")::get).defaultPath());
        assertEquals(Path.of(System.getProperty("user.home"), ".config/morning/config.yaml"),
                new ConfigLoader(validator, k -> null).defaultPath());
    }

    @Test
    void beanPathsBecomeYamlPaths() {
        assertEquals("morning.sections[1].include-orgs[0]",
                ConfigLoader.yamlPath("morning.sections[1].includeOrgs[0].<list element>"));
    }
}
