package com.example.service.logging;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.MDC;

public final class MDCPutUtil {

    private MDCPutUtil() {
    }

    public static void put(String key, String value) {
        if (StringUtils.isBlank(value)) {
            MDC.remove(key);
            return;
        }
        MDC.put(key, value);
    }
}
