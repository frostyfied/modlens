package com.modlens.core.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EnvironmentInfoTest {

    @Test
    @DisplayName("Should create EnvironmentInfo with current system properties")
    void shouldCreateCurrentEnvironment() {
        EnvironmentInfo env = EnvironmentInfo.createCurrent("1.21.1", "NeoForge", "21.1.266", "0.1.0-alpha");

        assertNotNull(env);
        assertEquals("1.21.1", env.minecraftVersion());
        assertEquals("NeoForge", env.loaderName());
        assertEquals("21.1.266", env.loaderVersion());
        assertEquals("0.1.0-alpha", env.modVersion());
        assertFalse(env.javaVersion().isBlank());
        assertFalse(env.osName().isBlank());
    }

    @Test
    @DisplayName("Should reject blank or null required fields")
    void shouldRejectInvalidFields() {
        assertThrows(NullPointerException.class, () -> new EnvironmentInfo(null, "NeoForge", "21.1.266", "0.1.0", "21", "Windows"));
        assertThrows(IllegalArgumentException.class, () -> new EnvironmentInfo("", "NeoForge", "21.1.266", "0.1.0", "21", "Windows"));
        assertThrows(IllegalArgumentException.class, () -> new EnvironmentInfo("1.21.1", "  ", "21.1.266", "0.1.0", "21", "Windows"));
    }
}
