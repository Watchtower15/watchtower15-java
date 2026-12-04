package com.watchtower15;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class SdkInfoTest {
    @Test
    void versionIsTheManifests() throws IOException {
        String manifest =
                Files.readAllLines(Path.of("gradle.properties")).stream()
                        .filter(line -> line.startsWith("version="))
                        .map(line -> line.substring("version=".length()).trim())
                        .findFirst()
                        .orElseThrow();
        assertEquals(manifest, SdkInfo.VERSION);
    }

    @Test
    void versionIsXYZ() {
        assertTrue(SdkInfo.VERSION.matches("^[0-9]+\\.[0-9]+\\.[0-9]+$"));
    }
}
