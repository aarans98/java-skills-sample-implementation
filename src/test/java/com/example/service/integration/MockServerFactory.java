package com.example.service.integration;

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

import java.util.Map;

import static org.mockito.Mockito.mock;

public final class MockServerFactory {

    public static ItemRepository mockItemRepository;
    public static RedisCacheRepository mockRedisCacheRepository;

    private MockServerFactory() {
    }

    public static Server createServer(int port) {
        mockItemRepository = mock(ItemRepository.class);
        mockRedisCacheRepository = mock(RedisCacheRepository.class);

        AppConfig config = new AppConfig(Map.of(ConfigConstants.APP_PORT, String.valueOf(port)));
        ItemController itemController = new ItemController(
                new ItemService(mockItemRepository, mockRedisCacheRepository), new ItemValidator());
        return new Server(config, new HealthCheckController(), itemController, new WideEventFilter(),
                mock(HikariDataSource.class));
    }
}
