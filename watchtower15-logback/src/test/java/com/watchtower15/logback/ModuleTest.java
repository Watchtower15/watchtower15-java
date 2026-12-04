package com.watchtower15.logback;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;

class ModuleTest {
    @Test
    void theModuleHasItsDescriptor() {
        assertNotNull(getClass().getResource("/module-info.class"));
    }
}
