package com.example.service.transformers;

import com.example.service.contracts.GenericResponse;
import com.example.service.model.Result;
import com.example.service.utils.ErrorUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import spark.Request;
import spark.Response;
import spark.Route;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ResultRouteTest {

    @Mock
    private Request request;
    @Mock
    private Response response;

    @Test
    void of_shouldWrapData_whenSuccess() throws Exception {
        Route route = ResultRoute.of(req -> Result.success("ok"));

        Object body = route.handle(request, response);

        assertEquals(new GenericResponse<>(true, "ok", null), body);
    }

    @Test
    void of_shouldSetStatusFromErrorCode_whenError() throws Exception {
        Route route = ResultRoute.of(req -> Result.withError(ErrorUtils.notFoundError("Item")));

        Object body = route.handle(request, response);

        verify(response).status(404);
        GenericResponse<?> generic = (GenericResponse<?>) body;
        assertFalse(generic.success());
        assertTrue(generic.data() == null);
        assertEquals("Item", generic.errors().getFirst().entity());
    }
}
