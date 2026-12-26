package com.example.service;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppConfigTest {

    @Test
    void fromEnv_shouldThrow_whenRequiredKeyMissing() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> AppConfig.fromEnv(Set.of("ITEM_SERVICE_TEST_MISSING_KEY")));

        assertTrue(e.getMessage().contains("ITEM_SERVICE_TEST_MISSING_KEY"));
    }

    @Test
    void getInt_shouldParseValue_orUseDefault() {
        AppConfig config = new AppConfig(Map.of("APP_PORT", "4100"));

        assertEquals(4100, config.getInt("APP_PORT", 4000));
        assertEquals(4000, config.getInt("MISSING", 4000));
    }

    @Test
    void getString_shouldUseDefault_whenValueBlank() {
        AppConfig config = new AppConfig(Map.of("EMPTY", " ", "HOST", "redis"));

        assertEquals("fallback", config.getString("EMPTY", "fallback"));
        assertEquals("redis", config.getString("HOST", "fallback"));
        assertEquals("redis", config.getString("HOST"));
    }
}
