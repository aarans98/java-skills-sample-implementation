package com.example.service.repository;

import com.example.service.model.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.exceptions.JedisConnectionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RedisCacheRepositoryTest {

    @Mock
    private JedisPool jedisPool;
    @Mock
    private Jedis jedis;

    private RedisCacheRepository repository;

    @BeforeEach
    void setUp() {
        repository = new RedisCacheRepository(jedisPool, 60);
    }

    @Test
    void get_shouldReturnValue_whenKeyExists() {
        when(jedisPool.getResource()).thenReturn(jedis);
        when(jedis.get("k")).thenReturn("v");

        Result<String> result = repository.get("k");

        assertFalse(result.hasErrors());
        assertEquals("v", result.data());
    }

    @Test
    void get_shouldReturnError_whenRedisUnavailable() {
        when(jedisPool.getResource()).thenThrow(new JedisConnectionException("down"));

        Result<String> result = repository.get("k");

        assertTrue(result.hasErrors());
        assertEquals("REDIS_GET_FAILED", result.errors().getFirst().cause());
    }

    @Test
    void set_shouldWriteWithTtl() {
        when(jedisPool.getResource()).thenReturn(jedis);

        Result<Void> result = repository.set("k", "v");

        assertFalse(result.hasErrors());
        verify(jedis).setex("k", 60, "v");
    }

    @Test
    void set_shouldReturnError_whenRedisUnavailable() {
        when(jedisPool.getResource()).thenThrow(new JedisConnectionException("down"));

        Result<Void> result = repository.set("k", "v");

        assertTrue(result.hasErrors());
        assertEquals("REDIS_SET_FAILED", result.errors().getFirst().cause());
    }

    @Test
    void delete_shouldDeleteKey() {
        when(jedisPool.getResource()).thenReturn(jedis);

        Result<Void> result = repository.delete("k");

        assertFalse(result.hasErrors());
        verify(jedis).del("k");
    }

    @Test
    void delete_shouldReturnError_whenRedisUnavailable() {
        when(jedisPool.getResource()).thenThrow(new JedisConnectionException("down"));

        Result<Void> result = repository.delete("k");

        assertTrue(result.hasErrors());
        assertEquals("REDIS_DELETE_FAILED", result.errors().getFirst().cause());
    }
}
