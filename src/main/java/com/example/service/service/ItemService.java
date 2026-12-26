package com.example.service.service;

import com.example.service.contracts.Item;
import com.example.service.contracts.ItemRequest;
import com.example.service.model.Result;
import com.example.service.repository.ItemRepository;
import com.example.service.repository.RedisCacheRepository;
import com.example.service.utils.ErrorUtils;
import com.example.service.utils.JsonUtil;
import lombok.RequiredArgsConstructor;

import java.util.Optional;
import java.util.UUID;

@RequiredArgsConstructor
public class ItemService {

    private static final String ENTITY = "Item";
    private static final String CACHE_KEY_PREFIX = "item:";

    private final ItemRepository itemRepository;
    private final RedisCacheRepository cache;

    public Result<Item> create(ItemRequest request) {
        Item item = new Item(UUID.randomUUID().toString(), request.name(), request.description());
        itemRepository.save(item);
        return Result.success(item);
    }

    public Result<Item> get(String id) {
        Result<String> cached = cache.get(cacheKey(id));
        if (!cached.hasErrors() && cached.data() != null) {
            return Result.success(JsonUtil.deserialize(cached.data(), Item.class));
        }

        Optional<Item> item = itemRepository.findById(id);
        if (item.isEmpty()) {
            return notFound();
        }

        cache.set(cacheKey(id), JsonUtil.serialize(item.get()));

        return Result.success(item.get());
    }

    public Result<Item> update(String id, ItemRequest request) {
        if (itemRepository.findById(id).isEmpty()) {
            return notFound();
        }

        Item item = new Item(id, request.name(), request.description());
        itemRepository.save(item);

        cache.delete(cacheKey(id));

        return Result.success(item);
    }

    public Result<Void> delete(String id) {
        if (!itemRepository.deleteById(id)) {
            return notFound();
        }

        cache.delete(cacheKey(id));

        return Result.success();
    }

    private static String cacheKey(String id) {
        return CACHE_KEY_PREFIX + id;
    }

    private static <T> Result<T> notFound() {
        return Result.withError(ErrorUtils.notFoundError(ENTITY));
    }
}
