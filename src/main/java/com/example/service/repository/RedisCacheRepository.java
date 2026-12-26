package com.example.service.repository;

import com.example.service.model.Result;
import com.example.service.utils.ErrorUtils;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

@Slf4j
@RequiredArgsConstructor
public class RedisCacheRepository {

    private final JedisPool jedisPool;
    private final int ttlSeconds;

    public Result<String> get(String key) {
        try (Jedis jedis = jedisPool.getResource()) {
            return Result.success(jedis.get(key));
        } catch (Exception e) {
            log.error("Redis get failed for key {}", key, e);
            return Result.withError(ErrorUtils.genericError("REDIS_GET_FAILED"));
        }
    }

    public Result<Void> set(String key, String value) {
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.setex(key, ttlSeconds, value);
            return Result.success();
        } catch (Exception e) {
            log.error("Redis set failed for key {}", key, e);
            return Result.withError(ErrorUtils.genericError("REDIS_SET_FAILED"));
        }
    }

    public Result<Void> delete(String key) {
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.del(key);
            return Result.success();
        } catch (Exception e) {
            log.error("Redis delete failed for key {}", key, e);
            return Result.withError(ErrorUtils.genericError("REDIS_DELETE_FAILED"));
        }
    }
}
