package com.example.service.logging.mdc;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ItemMDCTest {

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void addOperation_shouldSetOperationKey() {
        ItemMDC.addOperation("create_item");

        assertEquals("create_item", MDC.get("operation"));
    }

    @Test
    void addItemId_shouldSetItemIdKey() {
        ItemMDC.addItemId("42");

        assertEquals("42", MDC.get("item_id"));
    }

    @Test
    void addItemId_shouldRemoveKey_whenBlank() {
        ItemMDC.addItemId("42");

        ItemMDC.addItemId("");

        assertNull(MDC.get("item_id"));
    }
}
