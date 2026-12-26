package com.example.service.utils;

import com.example.service.contracts.Error;

import static com.example.service.constants.ErrorConstants.GENERIC_SERVER_ERROR;
import static com.example.service.constants.ErrorConstants.GENERIC_SERVER_ERROR_CODE;
import static com.example.service.constants.ErrorConstants.MALFORMED_DATA_CODE;
import static com.example.service.constants.ErrorConstants.NOT_FOUND_CODE;

public final class ErrorUtils {

    private ErrorUtils() {
    }

    public static Error genericError(String cause) {
        return new Error(GENERIC_SERVER_ERROR_CODE, GENERIC_SERVER_ERROR, cause);
    }

    public static Error malformedDataError(String entity, String cause) {
        return new Error(MALFORMED_DATA_CODE, entity, cause);
    }

    public static Error notFoundError(String entity) {
        return new Error(NOT_FOUND_CODE, entity, "NOT_FOUND");
    }
}
