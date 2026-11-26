package net.zakkak.morning.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import io.quarkus.runtime.annotations.RegisterForReflection;

/** Every record and enum in the Jackson-bound packages is registered for a native image. */
class NativeReflectionTest {

    private static final String[] PACKAGES = {
            "net.zakkak.morning.cache", "net.zakkak.morning.config", "net.zakkak.morning.llm",
            "net.zakkak.morning.summary" };

    @Test
    void everyRecordAndEnumIsRegistered() throws Exception {
        Set<String> expected = new TreeSet<>();
        for (JavaClass c : new ClassFileImporter().withImportOption(new ImportOption.DoNotIncludeTests())
                .importPackages(PACKAGES)) {
            if ((c.isRecord() || c.isEnum()) && !c.isAnonymousClass()
                    && Arrays.asList(PACKAGES).contains(c.getPackageName())) {
                expected.add(c.getName());
            }
        }
        RegisterForReflection annotation = Class.forName("net.zakkak.morning.cli.NativeReflection")
                .getAnnotation(RegisterForReflection.class);
        assertEquals(expected, new TreeSet<>(Arrays.asList(annotation.classNames())));
    }
}
