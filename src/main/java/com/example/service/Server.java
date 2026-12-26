package com.example.service;

import com.example.service.constants.ConfigConstants;
import com.example.service.contracts.GenericResponse;
import com.example.service.controller.HealthCheckController;
import com.example.service.controller.ItemController;
import com.example.service.interceptors.WideEventFilter;
import com.example.service.transformers.ResultRoute;
import com.example.service.utils.ErrorUtils;
import com.example.service.utils.JsonUtil;
import com.zaxxer.hikari.HikariDataSource;
import lombok.extern.slf4j.Slf4j;
import spark.Request;
import spark.Response;

import java.util.List;

import static spark.Spark.*;

@Slf4j
public record Server(AppConfig configuration,
                     HealthCheckController healthCheckController,
                     ItemController itemController,
                     WideEventFilter wideEventFilter,
                     HikariDataSource dataSource) {

    private static final String CONTENT_TYPE = "application/json;charset=utf-8";

    public void start() {
        port(configuration.getInt(ConfigConstants.APP_PORT, 4000));
        defaultResponseTransformer(JsonUtil::serialize);

        before(wideEventFilter::before);
        before((request, response) -> response.type(CONTENT_TYPE));

        get("/ping", healthCheckController::ping);

        path("/v1/items", () -> {
            post("", ResultRoute.of(itemController::create));
            get("/:id", ResultRoute.of(itemController::get));
            put("/:id", ResultRoute.of(itemController::update));
            delete("/:id", ResultRoute.of(itemController::delete));
        });

        exception(Exception.class, this::handleUnexpected);
        afterAfter(wideEventFilter::after);

        awaitInitialization();
        healthCheckController.beginServing();
    }

    public void stopServer() {
        healthCheckController.stopServing();
        stop();
        dataSource.close();
    }

    private void handleUnexpected(Exception e, Request request, Response response) {
        log.error("Unhandled error on {} {}", request.requestMethod(), request.pathInfo(), e);
        response.status(500);
        response.type(CONTENT_TYPE);
        response.body(JsonUtil.serialize(
                new GenericResponse<>(false, null, List.of(ErrorUtils.genericError("INTERNAL_ERROR")))));
    }
}
