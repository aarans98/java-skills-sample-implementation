package com.example.service.model;

import com.example.service.contracts.Error;

import java.util.List;

public record Result<T>(List<Error> errors, T data) {

    public static <T> Result<T> success(T data) {
        return new Result<>(List.of(), data);
    }

    public static <T> Result<T> success() {
        return new Result<>(List.of(), null);
    }

    public static <T> Result<T> error(List<Error> errors) {
        return new Result<>(errors, null);
    }

    public static <T> Result<T> withError(Error error) {
        return error(List.of(error));
    }

    public boolean hasErrors() {
        return !errors.isEmpty();
    }
}
