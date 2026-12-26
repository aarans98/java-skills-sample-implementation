package com.example.service.service;

import com.example.service.contracts.Error;
import com.example.service.contracts.Item;
import com.example.service.contracts.ItemRequest;
import com.example.service.model.Result;
import com.example.service.repository.ItemRepository;
import com.example.service.repository.RedisCacheRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ItemServiceTest {

    private static final String CACHED_JSON = "{\"id\":\"1\",\"name\":\"Book\",\"description\":\"d\"}";
    private static final Item ITEM = new Item("1", "Book", "d");

    @Mock
    private ItemRepository itemRepository;
    @Mock
    private RedisCacheRepository cache;

    private ItemService service;

    @BeforeEach
    void setUp() {
        service = new ItemService(itemRepository, cache);
    }

    @Test
    void create_shouldSaveItem() {
        Result<Item> result = service.create(new ItemRequest("Book", "d"));

        assertFalse(result.hasErrors());
        assertEquals("Book", result.data().name());
        verify(itemRepository).save(any(Item.class));
    }

    @Test
    void get_shouldReturnCachedItem_whenCacheHit() {
        when(cache.get("item:1")).thenReturn(Result.success(CACHED_JSON));

        Result<Item> result = service.get("1");

        assertEquals(ITEM, result.data());
        verifyNoInteractions(itemRepository);
    }

    @Test
    void get_shouldLoadFromStoreAndCache_whenCacheMiss() {
        when(cache.get("item:1")).thenReturn(Result.success(null));
        when(itemRepository.findById("1")).thenReturn(Optional.of(ITEM));

        Result<Item> result = service.get("1");

        assertEquals(ITEM, result.data());
        verify(cache).set(eq("item:1"), anyString());
    }

    @Test
    void get_shouldFallBackToStore_whenCacheErrors() {
        when(cache.get("item:1")).thenReturn(Result.error(
                List.of(new Error("500", "GENERIC_SERVER_ERROR", "REDIS_GET_FAILED"))));
        when(itemRepository.findById("1")).thenReturn(Optional.of(ITEM));

        Result<Item> result = service.get("1");

        assertFalse(result.hasErrors());
        assertEquals(ITEM, result.data());
    }

    @Test
    void get_shouldReturnNotFound_whenMissingEverywhere() {
        when(cache.get("item:1")).thenReturn(Result.success(null));
        when(itemRepository.findById("1")).thenReturn(Optional.empty());

        Result<Item> result = service.get("1");

        assertTrue(result.hasErrors());
        assertEquals("404", result.errors().getFirst().code());
        verify(cache, never()).set(anyString(), anyString());
    }

    @Test
    void get_shouldPropagate_whenStoreThrows() {
        when(cache.get("item:1")).thenReturn(Result.success(null));
        when(itemRepository.findById("1")).thenThrow(new RuntimeException("db down"));

        assertThrows(RuntimeException.class, () -> service.get("1"));
    }

    @Test
    void update_shouldReturnNotFound_whenMissing() {
        when(itemRepository.findById("1")).thenReturn(Optional.empty());

        Result<Item> result = service.update("1", new ItemRequest("Book", "d"));

        assertEquals("404", result.errors().getFirst().code());
        verify(itemRepository, never()).save(any(Item.class));
    }

    @Test
    void update_shouldSaveAndInvalidateCache_whenExists() {
        when(itemRepository.findById("1")).thenReturn(Optional.of(ITEM));

        Result<Item> result = service.update("1", new ItemRequest("Novel", "new"));

        assertEquals(new Item("1", "Novel", "new"), result.data());
        verify(itemRepository).save(new Item("1", "Novel", "new"));
        verify(cache).delete("item:1");
    }

    @Test
    void delete_shouldReturnNotFound_whenMissing() {
        when(itemRepository.deleteById("1")).thenReturn(false);

        Result<Void> result = service.delete("1");

        assertEquals("404", result.errors().getFirst().code());
        verify(cache, never()).delete(anyString());
    }

    @Test
    void delete_shouldInvalidateCache_whenExists() {
        when(itemRepository.deleteById("1")).thenReturn(true);

        Result<Void> result = service.delete("1");

        assertFalse(result.hasErrors());
        verify(cache).delete("item:1");
    }
}
