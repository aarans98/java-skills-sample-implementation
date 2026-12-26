package com.example.service.repository;

import com.example.service.contracts.Item;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jdbi.v3.core.Jdbi;

import java.util.Optional;

@Slf4j
@RequiredArgsConstructor
public class ItemRepository {

    private final Jdbi jdbi;

    public Optional<Item> findById(String id) {
        try {
            return jdbi.onDemand(ItemDBInterface.class).findById(id);
        } catch (RuntimeException e) {
            log.error("Item findById failed for id {}", id, e);
            throw e;
        }
    }

    public void save(Item item) {
        try {
            jdbi.onDemand(ItemDBInterface.class).upsert(item.id(), item.name(), item.description());
        } catch (RuntimeException e) {
            log.error("Item save failed for id {}", item.id(), e);
            throw e;
        }
    }

    public boolean deleteById(String id) {
        try {
            return jdbi.onDemand(ItemDBInterface.class).deleteById(id) > 0;
        } catch (RuntimeException e) {
            log.error("Item deleteById failed for id {}", id, e);
            throw e;
        }
    }
}
