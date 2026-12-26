package com.example.service.controller;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import spark.Request;
import spark.Response;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class HealthCheckControllerTest {

    @Mock
    private Request request;
    @Mock
    private Response response;

    @Test
    void ping_shouldReturnDown503_beforeServing() {
        HealthCheckController controller = new HealthCheckController();

        Object body = controller.ping(request, response);

        verify(response).status(503);
        assertEquals(Map.of("status", "DOWN"), body);
    }

    @Test
    void ping_shouldReturnUp_whenServing() {
        HealthCheckController controller = new HealthCheckController();
        controller.beginServing();

        Object body = controller.ping(request, response);

        verify(response, never()).status(anyInt());
        assertEquals(Map.of("status", "UP"), body);
    }

    @Test
    void ping_shouldReturnDown_afterStopServing() {
        HealthCheckController controller = new HealthCheckController();
        controller.beginServing();
        controller.stopServing();

        Object body = controller.ping(request, response);

        verify(response).status(503);
        assertEquals(Map.of("status", "DOWN"), body);
    }
}
