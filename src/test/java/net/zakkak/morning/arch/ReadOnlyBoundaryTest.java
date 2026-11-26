package net.zakkak.morning.arch;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import java.util.Set;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaCall;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** Constitution Principles II and III, enforced on the main code. */
@AnalyzeClasses(packages = "net.zakkak.morning", importOptions = ImportOption.DoNotIncludeTests.class)
class ReadOnlyBoundaryTest {

    @ArchTest
    static final ArchRule graphqlClientIsConfined = noClasses()
            .that().doNotHaveFullyQualifiedName("net.zakkak.morning.github.GraphQLQueries")
            .and().doNotHaveFullyQualifiedName("net.zakkak.morning.github.GraphQLClientProducer")
            .should().dependOnClassesThat().resideInAPackage("io.smallrye.graphql.client..")
            .because("only GraphQLQueries runs GraphQL, and only checked-in queries (Principle III)");

    @ArchTest
    static final ArchRule tokenIsReadOnlyByTheClientProducer = noClasses()
            .that().doNotHaveFullyQualifiedName("net.zakkak.morning.github.GraphQLClientProducer")
            .and().doNotHaveFullyQualifiedName("net.zakkak.morning.github.actions.ActionsClientProducer")
            .and().doNotHaveFullyQualifiedName("net.zakkak.morning.github.GitHubCredentials")
            .should().callMethod("net.zakkak.morning.github.GitHubCredentials", "token")
            .because("each secret is injected only into the client that needs it");

    /**
     * The hub4j methods that may be called (research R7). An allowlist, so that a mutator added by
     * a later hub4j release fails this rule instead of slipping through a denylist.
     */
    private static final Set<String> HUB4J_ALLOWED = Set.of(
            "GitHubBuilder.<init>", "GitHubBuilder.withEndpoint", "GitHubBuilder.withOAuthToken",
            "GitHubBuilder.build", "GitHubBuilder.withConnector",
            "GitHubConnector.send", "GitHubConnectorResponse.statusCode", "GitHubConnectorResponse.close",
            "GitHubConnectorRequest.url",
            "GitHub.getRepository",
            "GHRepository.queryWorkflowRuns", "GHRepository.getWorkflowRun", "GHRepository.getWorkflow",
            // 001 US2 (research R13, R15): one job by ID, and one PR's file diffs
            "GHRepository.getWorkflowJob", "GHRepository.getPullRequest", "GHPullRequest.listFiles",
            "GHWorkflowRunQueryBuilder.branch", "GHWorkflowRunQueryBuilder.event",
            "GHWorkflowRunQueryBuilder.status", "GHWorkflowRunQueryBuilder.created",
            "GHWorkflowRunQueryBuilder.list",
            "PagedIterable.withPageSize", "PagedIterable.iterator", "PagedIterable.toList",
            "PagedIterable._iterator",
            "PagedIterator.hasNext", "PagedIterator.next", "PagedIterator.nextPage",
            "GHWorkflowRun.listJobs",
            "GHWorkflowJob.downloadLogs");

    private static final DescribedPredicate<JavaCall<?>> DISALLOWED_HUB4J_CALL = new DescribedPredicate<>(
            "a hub4j method outside the read-only allowlist") {
        @Override
        public boolean test(JavaCall<?> call) {
            String owner = call.getTargetOwner().getName();
            if (!owner.startsWith("org.kohsuke.github.")) {
                return false;
            }
            String name = call.getName();
            int params = call.getTarget().getParameterTypes().size();
            if (params == 0 && (name.startsWith("get") || name.startsWith("is"))) {
                return false;
            }
            return !HUB4J_ALLOWED.contains(call.getTargetOwner().getSimpleName() + "." + name);
        }
    };

    @ArchTest
    static final ArchRule noHub4jMutators = noClasses()
            .should().callCodeUnitWhere(DISALLOWED_HUB4J_CALL)
            .because("the program never writes to GitHub (constitution Principle III)");

    @ArchTest
    static final ArchRule llmKeyPresenceIsCheckedInOnePlace = noClasses()
            .that().doNotHaveFullyQualifiedName("net.zakkak.morning.cli.LlmKeyCheck")
            .should().callCodeUnitWhere(new DescribedPredicate<JavaCall<?>>("System.getenv() (the whole environment)") {
                @Override
                public boolean test(JavaCall<?> call) {
                    return call.getTargetOwner().isEquivalentTo(System.class) && call.getName().equals("getenv")
                            && call.getTarget().getParameterTypes().isEmpty();
                }
            })
            .because("only LlmKeyCheck may look at the environment map, and only for key presence");

    @ArchTest
    static final ArchRule llmReachesGitHubOnlyThroughTheGateway = noClasses()
            .that().resideInAPackage("net.zakkak.morning.llm..")
            .should().dependOnClassesThat().resideInAnyPackage("org.kohsuke.github..", "io.smallrye.graphql.client..",
                    "net.zakkak.morning.github.actions..")
            .orShould().dependOnClassesThat().haveFullyQualifiedName("net.zakkak.morning.github.GraphQLQueries")
            .allowEmptyShould(true)
            .because("LLM tools reach GitHub only through github.gateway (constitution Principle II)");

    @ArchTest
    static final ArchRule hub4jIsConfined = noClasses()
            .that().resideOutsideOfPackage("net.zakkak.morning.github.actions..")
            .should().dependOnClassesThat().resideInAPackage("org.kohsuke.github..")
            .allowEmptyShould(true)
            .because("hub4j is only for what GraphQL does not expose (ADR-0004)");

    @ArchTest
    static final ArchRule noHttpClientsOutsideGithub = noClasses()
            .that().resideOutsideOfPackage("net.zakkak.morning.github..")
            .should().dependOnClassesThat().resideInAnyPackage("java.net.http..", "io.vertx..")
            .because("all external access goes through the read-only GitHub package");

    @ArchTest
    static final ArchRule githubPackageDoesNotDependOnFeatures = classes()
            .that().resideInAPackage("net.zakkak.morning.github..")
            .should().onlyDependOnClassesThat().resideOutsideOfPackages("net.zakkak.morning.prs..",
                    "net.zakkak.morning.cli..", "net.zakkak.morning.render..", "net.zakkak.morning.ci..",
                    "net.zakkak.morning.llm..", "net.zakkak.morning.cache..");
}
