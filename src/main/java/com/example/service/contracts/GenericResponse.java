package com.example.service.contracts;

import java.util.List;

public record GenericResponse<T>(boolean success, T data, List<Error> errors) {
}
