package com.example.service.transformers;

import com.example.service.contracts.GenericResponse;
import com.example.service.model.Result;
import spark.Request;
import spark.Route;

import java.util.function.Function;

public final class ResultRoute {

    private ResultRoute() {
    }

    public static Route of(Function<Request, Result<?>> handler) {
        return (request, response) -> {
            Result<?> result = handler.apply(request);
            if (!result.hasErrors()) {
                Object data = result.data();
                return new GenericResponse<>(true, data, null);
            }
            response.status(Integer.parseInt(result.errors().getFirst().code()));
            return new GenericResponse<>(false, null, result.errors());
        };
    }
}
