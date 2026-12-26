package com.example.service.validators;

import com.example.service.contracts.ItemRequest;
import com.example.service.model.Result;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemValidatorTest {

    private final ItemValidator validator = new ItemValidator();

    @Test
    void validate_shouldReturnRequest_whenNameProvided() {
        Result<ItemRequest> result = validator.validate("{\"name\":\"Book\",\"description\":\"d\"}");

        assertFalse(result.hasErrors());
        assertEquals("Book", result.data().name());
        assertEquals("d", result.data().description());
    }

    @Test
    void validate_shouldReturnError_whenBodyMissing() {
        Result<ItemRequest> result = validator.validate(null);

        assertTrue(result.hasErrors());
        assertEquals("BODY_MISSING", result.errors().getFirst().cause());
    }

    @Test
    void validate_shouldReturnError_whenJsonInvalid() {
        Result<ItemRequest> result = validator.validate("{bad");

        assertTrue(result.hasErrors());
        assertEquals("400", result.errors().getFirst().code());
        assertEquals("INVALID_JSON", result.errors().getFirst().cause());
    }

    @Test
    void validate_shouldReturnError_whenNameBlank() {
        Result<ItemRequest> result = validator.validate("{\"name\":\" \"}");

        assertTrue(result.hasErrors());
        assertEquals("NAME_CANNOT_BE_BLANK", result.errors().getFirst().cause());
    }

    @Test
    void validate_shouldReturnError_whenBodyIsJsonNull() {
        Result<ItemRequest> result = validator.validate("null");

        assertTrue(result.hasErrors());
        assertEquals("NAME_CANNOT_BE_BLANK", result.errors().getFirst().cause());
    }
}
