package com.example.service.interceptors;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.MDC;
import spark.Request;
import spark.Response;

import java.util.UUID;

@Slf4j
public class WideEventFilter {

    private static final String ATTACHED_ATTRIBUTE = "_we.attached";
    private static final String START_TIME_ATTRIBUTE = "_we.start_time";

    private static final String HEADER_CORRELATION_ID = "Correlation-ID";
    private static final String HEADER_DEBUG_ID = "debug-id";
    private static final String HEADER_USER_AGENT = "User-Agent";

    private static final String HEALTH_PATH = "/ping";
    private static final String HTTP_HEAD = "HEAD";

    private static final String MDC_CORRELATION_ID = "correlation_id";
    private static final String MDC_HTTP_METHOD = "http_method";
    private static final String MDC_HTTP_PATH = "http_path";
    private static final String MDC_HTTP_STATUS = "http_status";
    private static final String MDC_DURATION_MS = "duration_ms";
    private static final String MDC_USER_AGENT = "user_agent";

    public void before(Request request, Response response) {
        if (HEALTH_PATH.equals(request.pathInfo()) || HTTP_HEAD.equals(request.requestMethod())) {
            return;
        }

        request.attribute(ATTACHED_ATTRIBUTE, true);
        request.attribute(START_TIME_ATTRIBUTE, System.currentTimeMillis());

        String correlationId = resolveCorrelationId(request);
        response.header(HEADER_CORRELATION_ID, correlationId);

        MDC.put(MDC_CORRELATION_ID, correlationId);
        MDC.put(MDC_HTTP_METHOD, request.requestMethod());
        MDC.put(MDC_HTTP_PATH, request.pathInfo());
        putIfPresent(MDC_USER_AGENT, request.headers(HEADER_USER_AGENT));
    }

    public void after(Request request, Response response) {
        if (!Boolean.TRUE.equals(request.attribute(ATTACHED_ATTRIBUTE))) {
            return;
        }

        try {
            int status = response.status();
            Long startTime = request.attribute(START_TIME_ATTRIBUTE);
            MDC.put(MDC_HTTP_STATUS, String.valueOf(status));
            MDC.put(MDC_DURATION_MS, String.valueOf(System.currentTimeMillis() - startTime));

            if (status >= 500) {
                log.error("request completed");
            } else {
                log.info("request completed");
            }
        } finally {
            MDC.clear();
        }
    }

    private String resolveCorrelationId(Request request) {
        String correlationId = StringUtils.firstNonBlank(
                request.headers(HEADER_CORRELATION_ID),
                request.headers(HEADER_DEBUG_ID));
        return correlationId != null ? correlationId : UUID.randomUUID().toString();
    }

    private static void putIfPresent(String key, String value) {
        if (StringUtils.isNotBlank(value)) {
            MDC.put(key, value);
        }
    }
}
