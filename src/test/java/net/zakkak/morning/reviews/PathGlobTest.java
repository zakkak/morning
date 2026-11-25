package net.zakkak.morning.reviews;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

/** Research R3: git-style globs, checked with every reference glob. */
class PathGlobTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "**/graal/**                          | graal/A.java                       | true",
            "**/graal/**                          | x/y/graal/z/B.java                 | true",
            "**/graal/**                          | graalvm/A.java                     | false",
            "**/graal/**                          | x/graal                            | false",
            "**/*Substitution*.java               | a/b/FooSubstitutions.java          | true",
            "**/*Substitution*.java               | FooSubstitution.java               | true",
            "**/*Substitution*.java               | a/Substitution.txt                 | false",
            "core/deployment/**/pkg/steps/Native* | core/deployment/src/main/java/io/quarkus/deployment/pkg/steps/NativeImageBuildStep.java | true",
            "core/deployment/**/pkg/steps/Native* | core/deployment/pkg/steps/NativeX.java | true",
            "core/deployment/**/pkg/steps/Native* | core/deployment/src/pkg/steps/Native/x.java | false",
            "integration-tests/**/native*         | integration-tests/main/native-image.properties | true",
            "integration-tests/**/native*         | other/main/native-image.properties | false",
            "**/*.native.*                        | a/application.native.properties    | true",
            "**/*.native.*                        | a/application.properties           | false",
            "**/reflect-config*.json              | reflect-config.json                | true",
            "**/reflect-config*.json              | a/b/reflect-config-x.json          | true",
            "**/nativeimage/**                    | core/runtime/nativeimage/Foo.java  | true",
            "a?c                                  | abc                                | true",
            "a?c                                  | a/c                                | false",
            "**/graal/**                          | x/Graal/A.java                     | false",
            "docs/**                              | docs/a/b.md                        | true",
            "*.md                                 | a/README.md                        | false",
            "a.b                                  | aXb                                | false",
    })
    void matches(String glob, String path, boolean expected) {
        assertEquals(expected, PathGlob.compile(glob).matches(path), glob + " vs " + path);
    }

    @Test
    void blankGlobIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> PathGlob.compile(""));
        assertThrows(IllegalArgumentException.class, () -> PathGlob.compile("  "));
    }
}
