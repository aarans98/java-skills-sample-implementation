package com.example.service.integration;

import com.example.service.Server;
import com.example.service.contracts.Item;
import com.example.service.model.Result;
import com.example.service.utils.JsonUtil;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ItemApiIntegrationTest {

    private static final String CORRELATION_HEADER = "Correlation-ID";
    private static final String ITEM_ID = "item-1";
    private static final String ITEM_PATH = "/v1/items/" + ITEM_ID;
    private static final String CACHE_KEY = "item:" + ITEM_ID;
    private static final Item ITEM = new Item(ITEM_ID, "Book", "d");
    private static final String ITEM_BODY = "{\"name\":\"Book\",\"description\":\"d\"}";

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private static Server server;
    private static String baseUrl;

    @BeforeAll
    static void startServer() throws IOException {
        int port = freePort();
        server = MockServerFactory.createServer(port);
        server.start();
        baseUrl = "http://localhost:" + port;
    }

    @AfterAll
    static void stopServer() {
        server.stopServer();
    }

    @BeforeEach
    void resetMocks() {
        reset(MockServerFactory.mockItemRepository, MockServerFactory.mockRedisCacheRepository);
    }

    @Test
    void ping_shouldReturnUp() throws Exception {
        HttpResponse<String> response = send("GET", "/ping", null, null);

        assertEquals(200, response.statusCode());
        assertEquals("UP", json(response).get("status").getAsString());
    }

    @Test
    void create_shouldPersistAndReturnItem() throws Exception {
        HttpResponse<String> response = send("POST", "/v1/items", ITEM_BODY, null);

        assertEquals(200, response.statusCode());
        assertEquals("Book", data(response).get("name").getAsString());
        verify(MockServerFactory.mockItemRepository).save(any(Item.class));
    }

    @Test
    void create_shouldReturn400_whenNameBlank() throws Exception {
        HttpResponse<String> response = send("POST", "/v1/items", "{\"name\":\"\"}", null);

        assertEquals(400, response.statusCode());
        assertFalse(json(response).get("success").getAsBoolean());
    }

    @Test
    void get_shouldReturnItemFromStore_whenCacheMiss() throws Exception {
        stubCacheMiss();
        when(MockServerFactory.mockItemRepository.findById(ITEM_ID)).thenReturn(Optional.of(ITEM));

        HttpResponse<String> response = send("GET", ITEM_PATH, null, null);

        assertEquals(200, response.statusCode());
        assertEquals("Book", data(response).get("name").getAsString());
        verify(MockServerFactory.mockRedisCacheRepository).set(anyString(), anyString());
    }

    @Test
    void get_shouldReturnItemFromCache_whenCacheHit() throws Exception {
        when(MockServerFactory.mockRedisCacheRepository.get(CACHE_KEY))
                .thenReturn(Result.success(JsonUtil.serialize(ITEM)));

        HttpResponse<String> response = send("GET", ITEM_PATH, null, null);

        assertEquals(200, response.statusCode());
        assertEquals("Book", data(response).get("name").getAsString());
        verify(MockServerFactory.mockItemRepository, never()).findById(anyString());
    }

    @Test
    void get_shouldReturn404_whenItemMissing() throws Exception {
        stubCacheMiss();
        when(MockServerFactory.mockItemRepository.findById(ITEM_ID)).thenReturn(Optional.empty());

        HttpResponse<String> response = send("GET", ITEM_PATH, null, null);

        assertEquals(404, response.statusCode());
        assertFalse(json(response).get("success").getAsBoolean());
    }

    @Test
    void update_shouldReplaceItemAndInvalidateCache() throws Exception {
        when(MockServerFactory.mockItemRepository.findById(ITEM_ID)).thenReturn(Optional.of(ITEM));

        HttpResponse<String> response = send("PUT", ITEM_PATH, "{\"name\":\"Novel\"}", null);

        assertEquals(200, response.statusCode());
        verify(MockServerFactory.mockItemRepository).save(any(Item.class));
        verify(MockServerFactory.mockRedisCacheRepository).delete(CACHE_KEY);
    }

    @Test
    void update_shouldReturn404_whenItemMissing() throws Exception {
        when(MockServerFactory.mockItemRepository.findById(ITEM_ID)).thenReturn(Optional.empty());

        HttpResponse<String> response = send("PUT", ITEM_PATH, "{\"name\":\"Novel\"}", null);

        assertEquals(404, response.statusCode());
        verify(MockServerFactory.mockItemRepository, never()).save(any(Item.class));
    }

    @Test
    void delete_shouldRemoveItemAndInvalidateCache() throws Exception {
        when(MockServerFactory.mockItemRepository.deleteById(ITEM_ID)).thenReturn(true);

        HttpResponse<String> response = send("DELETE", ITEM_PATH, null, null);

        assertEquals(200, response.statusCode());
        verify(MockServerFactory.mockRedisCacheRepository).delete(CACHE_KEY);
    }

    @Test
    void delete_shouldReturn404_whenItemMissing() throws Exception {
        when(MockServerFactory.mockItemRepository.deleteById(ITEM_ID)).thenReturn(false);

        HttpResponse<String> response = send("DELETE", ITEM_PATH, null, null);

        assertEquals(404, response.statusCode());
        verify(MockServerFactory.mockRedisCacheRepository, never()).delete(anyString());
    }

    @Test
    void request_shouldEchoCorrelationId() throws Exception {
        stubCacheMiss();
        when(MockServerFactory.mockItemRepository.findById(ITEM_ID)).thenReturn(Optional.empty());

        HttpResponse<String> response = send("GET", ITEM_PATH, null, Map.of(CORRELATION_HEADER, "corr-it-1"));

        assertTrue(response.headers().firstValue(CORRELATION_HEADER).isPresent());
        assertEquals("corr-it-1", response.headers().firstValue(CORRELATION_HEADER).get());
    }

    private static void stubCacheMiss() {
        when(MockServerFactory.mockRedisCacheRepository.get(CACHE_KEY)).thenReturn(Result.success(null));
    }

    private static HttpResponse<String> send(String method, String path, String body,
                                             Map<String, String> headers) throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .header("Content-Type", "application/json")
                .method(method, body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (headers != null) {
            headers.forEach(builder::header);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static JsonObject json(HttpResponse<String> response) {
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    private static JsonObject data(HttpResponse<String> response) {
        return json(response).getAsJsonObject("data");
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
