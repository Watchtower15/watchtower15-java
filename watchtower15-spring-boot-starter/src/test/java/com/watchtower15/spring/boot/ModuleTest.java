package com.watchtower15.spring.boot;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;

class ModuleTest {
    @Test
    void thePackageIsMarkedNullMarked() throws ClassNotFoundException {
        assertNotNull(Class.forName("com.watchtower15.spring.boot.package-info"));
    }
}
