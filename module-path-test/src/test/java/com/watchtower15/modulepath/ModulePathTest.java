package com.watchtower15.modulepath;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.module.Configuration;
import java.lang.module.ModuleFinder;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Resolves the SDK's five modules on a module path, as a modular application meets them (§3.6). */
class ModulePathTest {
    private static final List<String> ROOTS =
            List.of(
                    "com.watchtower15",
                    "com.watchtower15.logback",
                    "com.watchtower15.log4j2",
                    "com.watchtower15.micrometer",
                    "com.watchtower15.spring.boot");

    private static ModuleFinder finder() {
        Path[] entries =
                Arrays.stream(
                                System.getProperty("wt15.modulePath")
                                        .split(java.io.File.pathSeparator))
                        .map(Path::of)
                        .toArray(Path[]::new);
        return ModuleFinder.of(entries);
    }

    @Test
    void theFiveModulesResolve() {
        ModuleFinder finder = finder();
        Configuration configuration =
                Configuration.resolve(
                        finder,
                        List.of(ModuleLayer.boot().configuration()),
                        ModuleFinder.of(),
                        ROOTS);
        for (String root : ROOTS) {
            assertTrue(configuration.findModule(root).isPresent(), root + " is resolved");
        }
    }

    @Test
    void theCoreIsNamedAndNotAutomatic() {
        var reference = finder().find("com.watchtower15").orElseThrow();
        assertTrue(reference.descriptor().isOpen() == false);
        assertEquals(
                Set.of("java.net.http", "com.fasterxml.jackson.core", "org.jspecify"),
                reference.descriptor().requires().stream()
                        .map(r -> r.name())
                        .filter(n -> !n.equals("java.base"))
                        .collect(java.util.stream.Collectors.toSet()));
        assertTrue(!reference.descriptor().isAutomatic());
    }

    @Test
    void theIntegrationModulesAreNamedAsSpecified() {
        assertTrue(
                !finder().find("com.watchtower15.logback")
                        .orElseThrow()
                        .descriptor()
                        .isAutomatic());
        assertTrue(
                !finder().find("com.watchtower15.log4j2").orElseThrow().descriptor().isAutomatic());
        assertTrue(
                finder().find("com.watchtower15.micrometer")
                        .orElseThrow()
                        .descriptor()
                        .isAutomatic());
        assertTrue(
                finder().find("com.watchtower15.spring.boot")
                        .orElseThrow()
                        .descriptor()
                        .isAutomatic());
    }
}
