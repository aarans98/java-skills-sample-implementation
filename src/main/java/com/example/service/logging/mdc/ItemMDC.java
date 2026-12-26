package com.example.service.logging.mdc;

import com.example.service.logging.MDCPutUtil;

/** Item domain MDC fields. */
public final class ItemMDC {

    private static final String OPERATION = "operation";
    private static final String ITEM_ID = "item_id";

    private ItemMDC() {
    }

    public static void addOperation(String operation) {
        MDCPutUtil.put(OPERATION, operation);
    }

    public static void addItemId(String itemId) {
        MDCPutUtil.put(ITEM_ID, itemId);
    }
}
