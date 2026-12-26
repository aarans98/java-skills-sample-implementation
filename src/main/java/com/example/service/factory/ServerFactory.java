package com.example.service.factory;

import com.example.service.AppConfig;
import com.example.service.Server;
import com.example.service.constants.ConfigConstants;
import com.example.service.controller.HealthCheckController;
import com.example.service.controller.ItemController;
import com.example.service.interceptors.WideEventFilter;
import com.example.service.repository.ItemRepository;
import com.example.service.repository.RedisCacheRepository;
import com.example.service.service.ItemService;
import com.example.service.validators.ItemValidator;
import com.zaxxer.hikari.HikariDataSource;
import org.jdbi.v3.core.Jdbi;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;

import java.util.Set;

public final class ServerFactory {

    private ServerFactory() {
    }

    public static Server createServer() {
        AppConfig config = AppConfig.fromEnv(Set.of(
                ConfigConstants.REDIS_HOST,
                ConfigConstants.DB_HOST,
                ConfigConstants.DB_NAME,
                ConfigConstants.DB_USERNAME,
                ConfigConstants.DB_PASSWORD));
        JedisPool jedisPool = new JedisPool(
                new JedisPoolConfig(),
                config.getString(ConfigConstants.REDIS_HOST, "localhost"),
                config.getInt(ConfigConstants.REDIS_PORT, 6379),
                config.getInt(ConfigConstants.REDIS_TIMEOUT_MS, 500),
                config.getString(ConfigConstants.REDIS_PASSWORD, null));
        HikariDataSource dataSource = DBFactory.createDataSource(config);
        return createServer(config, jedisPool, dataSource);
    }

    public static Server createServer(AppConfig config, JedisPool jedisPool, HikariDataSource dataSource) {
        Jdbi jdbi = DBFactory.createJdbi(dataSource);
        RedisCacheRepository cache = new RedisCacheRepository(
                jedisPool, config.getInt(ConfigConstants.REDIS_CACHE_TTL_SECONDS, 300));
        ItemService itemService = new ItemService(new ItemRepository(jdbi), cache);
        ItemController itemController = new ItemController(itemService, new ItemValidator());
        return new Server(config, new HealthCheckController(), itemController, new WideEventFilter(), dataSource);
    }
}
