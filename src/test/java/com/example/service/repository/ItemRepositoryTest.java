package com.example.service.repository;

import com.example.service.contracts.Item;
import org.jdbi.v3.core.Jdbi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ItemRepositoryTest {

    @Mock
    private Jdbi jdbi;
    @Mock
    private ItemDBInterface itemDB;

    private ItemRepository repository;

    @BeforeEach
    void setUp() {
        when(jdbi.onDemand(ItemDBInterface.class)).thenReturn(itemDB);
        repository = new ItemRepository(jdbi);
    }

    @Test
    void findById_shouldReturnItem_whenPresent() {
        Item item = new Item("1", "Book", "d");
        when(itemDB.findById("1")).thenReturn(Optional.of(item));

        assertEquals(Optional.of(item), repository.findById("1"));
    }

    @Test
    void findById_shouldReturnEmpty_whenMissing() {
        when(itemDB.findById("missing")).thenReturn(Optional.empty());

        assertFalse(repository.findById("missing").isPresent());
    }

    @Test
    void findById_shouldRethrow_whenDbFails() {
        doThrow(new IllegalStateException("db down")).when(itemDB).findById("1");

        assertThrows(IllegalStateException.class, () -> repository.findById("1"));
    }

    @Test
    void save_shouldUpsertAllFields() {
        repository.save(new Item("1", "Book", "d"));

        verify(itemDB).upsert("1", "Book", "d");
    }

    @Test
    void save_shouldPassNullDescription() {
        repository.save(new Item("1", "Book", null));

        verify(itemDB).upsert("1", "Book", null);
    }

    @Test
    void save_shouldRethrow_whenDbFails() {
        doThrow(new IllegalStateException("db down")).when(itemDB).upsert(anyString(), anyString(), anyString());

        assertThrows(IllegalStateException.class, () -> repository.save(new Item("1", "Book", "d")));
    }

    @Test
    void deleteById_shouldReturnTrue_whenRowDeleted() {
        when(itemDB.deleteById("1")).thenReturn(1);

        assertTrue(repository.deleteById("1"));
    }

    @Test
    void deleteById_shouldReturnFalse_whenNoRowDeleted() {
        when(itemDB.deleteById("missing")).thenReturn(0);

        assertFalse(repository.deleteById("missing"));
    }

    @Test
    void deleteById_shouldRethrow_whenDbFails() {
        doThrow(new IllegalStateException("db down")).when(itemDB).deleteById("1");

        assertThrows(IllegalStateException.class, () -> repository.deleteById("1"));
    }
}
