package com.example.service.repository.mapper;

import com.example.service.contracts.Item;
import org.jdbi.v3.core.mapper.RowMapper;
import org.jdbi.v3.core.statement.StatementContext;

import java.sql.ResultSet;
import java.sql.SQLException;

public class ItemMapper implements RowMapper<Item> {

    @Override
    public Item map(ResultSet rs, StatementContext ctx) throws SQLException {
        return new Item(
                rs.getString("id"),
                rs.getString("name"),
                rs.getString("description"));
    }
}
