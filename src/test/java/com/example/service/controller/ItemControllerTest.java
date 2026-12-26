package com.example.service.controller;

import com.example.service.contracts.Item;
import com.example.service.contracts.ItemRequest;
import com.example.service.model.Result;
import com.example.service.service.ItemService;
import com.example.service.validators.ItemValidator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import spark.Request;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ItemControllerTest {

    private static final Item ITEM = new Item("1", "Book", "d");

    @Mock
    private ItemService itemService;
    @Mock
    private Request request;

    private ItemController controller;

    @BeforeEach
    void setUp() {
        controller = new ItemController(itemService, new ItemValidator());
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void create_shouldDelegateToService_whenBodyValid() {
        when(request.body()).thenReturn("{\"name\":\"Book\"}");
        when(itemService.create(any(ItemRequest.class))).thenReturn(Result.success(ITEM));

        Result<Item> result = controller.create(request);

        assertEquals(ITEM, result.data());
    }

    @Test
    void create_shouldReturnValidationError_whenBodyInvalid() {
        when(request.body()).thenReturn("{bad");

        Result<Item> result = controller.create(request);

        assertTrue(result.hasErrors());
        verifyNoInteractions(itemService);
    }

    @Test
    void get_shouldDelegateToService_withPathParam() {
        when(request.params(":id")).thenReturn("1");
        when(itemService.get("1")).thenReturn(Result.success(ITEM));

        assertEquals(ITEM, controller.get(request).data());
        assertEquals("get_item", MDC.get("operation"));
        assertEquals("1", MDC.get("item_id"));
    }

    @Test
    void update_shouldDelegateToService_whenBodyValid() {
        when(request.params(":id")).thenReturn("1");
        when(request.body()).thenReturn("{\"name\":\"Novel\"}");
        when(itemService.update(any(String.class), any(ItemRequest.class)))
                .thenReturn(Result.success(new Item("1", "Novel", null)));

        Result<Item> result = controller.update(request);

        assertFalse(result.hasErrors());
        assertEquals("Novel", result.data().name());
    }

    @Test
    void update_shouldReturnValidationError_whenBodyBlankName() {
        when(request.body()).thenReturn("{\"name\":\"\"}");

        Result<Item> result = controller.update(request);

        assertTrue(result.hasErrors());
        verifyNoInteractions(itemService);
    }

    @Test
    void delete_shouldDelegateToService() {
        when(request.params(":id")).thenReturn("1");
        when(itemService.delete("1")).thenReturn(Result.success());

        Result<Void> result = controller.delete(request);

        assertFalse(result.hasErrors());
        verify(itemService).delete("1");
    }
}
