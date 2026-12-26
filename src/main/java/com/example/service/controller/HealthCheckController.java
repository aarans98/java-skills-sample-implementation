package com.example.service.controller;

import spark.Request;
import spark.Response;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public class HealthCheckController {

    private final AtomicBoolean serving = new AtomicBoolean(false);

    public Object ping(Request request, Response response) {
        if (!serving.get()) {
            response.status(503);
            return Map.of("status", "DOWN");
        }
        return Map.of("status", "UP");
    }

    public void beginServing() {
        serving.set(true);
    }

    public void stopServing() {
        serving.set(false);
    }
}
