package com.example.service.interceptors;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import spark.Request;
import spark.Response;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class WideEventFilterTest {

    @Mock
    private Request request;
    @Mock
    private Response response;

    private WideEventFilter filter;
    private Logger logger;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void setUp() {
        filter = new WideEventFilter();
        logger = (Logger) LoggerFactory.getLogger(WideEventFilter.class);
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(appender);
        MDC.clear();
    }

    @Test
    void before_shouldSkipHealthPath() {
        when(request.pathInfo()).thenReturn("/ping");
        when(request.requestMethod()).thenReturn("GET");

        filter.before(request, response);

        verify(request, never()).attribute(anyString(), any());
        verify(response, never()).header(anyString(), anyString());
        assertNull(MDC.get("correlation_id"));
    }

    @Test
    void before_shouldSkipHeadRequests() {
        when(request.pathInfo()).thenReturn("/v1/items/1");
        when(request.requestMethod()).thenReturn("HEAD");

        filter.before(request, response);

        verify(request, never()).attribute(anyString(), any());
        assertNull(MDC.get("correlation_id"));
    }

    @Test
    void before_shouldUseCorrelationIdHeader() {
        when(request.pathInfo()).thenReturn("/v1/items/1");
        when(request.requestMethod()).thenReturn("GET");
        when(request.headers("Correlation-ID")).thenReturn("corr-123");
        when(request.headers("User-Agent")).thenReturn("agent/1.0");

        filter.before(request, response);

        verify(response).header("Correlation-ID", "corr-123");
        assertEquals("corr-123", MDC.get("correlation_id"));
        assertEquals("GET", MDC.get("http_method"));
        assertEquals("/v1/items/1", MDC.get("http_path"));
        assertEquals("agent/1.0", MDC.get("user_agent"));
    }

    @Test
    void before_shouldFallBackToDebugIdHeader() {
        when(request.pathInfo()).thenReturn("/v1/items/1");
        when(request.requestMethod()).thenReturn("GET");
        when(request.headers("Correlation-ID")).thenReturn(" ");
        when(request.headers("debug-id")).thenReturn("debug-456");

        filter.before(request, response);

        verify(response).header("Correlation-ID", "debug-456");
        assertEquals("debug-456", MDC.get("correlation_id"));
    }

    @Test
    void before_shouldGenerateCorrelationIdWhenHeadersMissing() {
        when(request.pathInfo()).thenReturn("/v1/items/1");
        when(request.requestMethod()).thenReturn("GET");

        filter.before(request, response);

        String correlationId = MDC.get("correlation_id");
        assertNotNull(correlationId);
        verify(response).header("Correlation-ID", correlationId);
        assertNull(MDC.get("user_agent"));
    }

    @Test
    void after_shouldEmitInfoWithStatusAndDuration() {
        when(request.pathInfo()).thenReturn("/v1/items/1");
        when(request.requestMethod()).thenReturn("GET");
        when(request.headers("Correlation-ID")).thenReturn("corr-ok");
        when(request.attribute("_we.attached")).thenReturn(true);
        when(request.attribute("_we.start_time")).thenReturn(System.currentTimeMillis() - 25);
        when(response.status()).thenReturn(200);
        filter.before(request, response);

        filter.after(request, response);

        List<ILoggingEvent> events = appender.list;
        assertEquals(1, events.size());
        assertEquals(Level.INFO, events.getFirst().getLevel());
        assertEquals("request completed", events.getFirst().getFormattedMessage());
        Map<String, String> mdc = events.getFirst().getMDCPropertyMap();
        assertEquals("corr-ok", mdc.get("correlation_id"));
        assertEquals("200", mdc.get("http_status"));
        assertNotNull(mdc.get("duration_ms"));
        assertNull(MDC.get("correlation_id"));
    }

    @Test
    void after_shouldEmitErrorOn5xx() {
        when(request.pathInfo()).thenReturn("/v1/items/1");
        when(request.requestMethod()).thenReturn("GET");
        when(request.attribute("_we.attached")).thenReturn(true);
        when(request.attribute("_we.start_time")).thenReturn(System.currentTimeMillis());
        when(response.status()).thenReturn(500);
        filter.before(request, response);

        filter.after(request, response);

        assertEquals(Level.ERROR, appender.list.getFirst().getLevel());
        assertEquals("500", appender.list.getFirst().getMDCPropertyMap().get("http_status"));
    }

    @Test
    void after_shouldDoNothingWhenRequestNotAttached() {
        filter.after(request, response);

        assertEquals(0, appender.list.size());
        verify(response, never()).status();
    }
}
