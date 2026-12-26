package com.example.service.logging;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class MDCPutUtilTest {

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void put_shouldSetValue_whenNotBlank() {
        MDCPutUtil.put("key", "value");

        assertEquals("value", MDC.get("key"));
    }

    @Test
    void put_shouldRemoveKey_whenValueBlank() {
        MDC.put("key", "old");

        MDCPutUtil.put("key", " ");

        assertNull(MDC.get("key"));
    }

    @Test
    void put_shouldRemoveKey_whenValueNull() {
        MDC.put("key", "old");

        MDCPutUtil.put("key", null);

        assertNull(MDC.get("key"));
    }
}
