package com.example.service.repository;

import com.example.service.contracts.Item;
import com.example.service.repository.mapper.ItemMapper;
import org.jdbi.v3.sqlobject.customizer.Bind;
import org.jdbi.v3.sqlobject.statement.SqlQuery;
import org.jdbi.v3.sqlobject.statement.SqlUpdate;
import org.jdbi.v3.sqlobject.config.RegisterRowMapper;

import java.util.Optional;

public interface ItemDBInterface {

    @RegisterRowMapper(ItemMapper.class)
    @SqlQuery("SELECT id, name, description FROM items WHERE id = :id")
    Optional<Item> findById(@Bind("id") String id);

    @SqlUpdate("INSERT INTO items (id, name, description) VALUES (:id, :name, :description) "
            + "ON CONFLICT (id) DO UPDATE SET name = EXCLUDED.name, "
            + "description = EXCLUDED.description, updated_at = now()")
    void upsert(@Bind("id") String id, @Bind("name") String name, @Bind("description") String description);

    @SqlUpdate("DELETE FROM items WHERE id = :id")
    int deleteById(@Bind("id") String id);
}
