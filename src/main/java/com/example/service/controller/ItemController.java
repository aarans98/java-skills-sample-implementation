package com.example.service.controller;

import com.example.service.contracts.Item;
import com.example.service.contracts.ItemRequest;
import com.example.service.logging.mdc.ItemMDC;
import com.example.service.model.Result;
import com.example.service.service.ItemService;
import com.example.service.validators.ItemValidator;
import lombok.RequiredArgsConstructor;
import spark.Request;

@RequiredArgsConstructor
public class ItemController {

    private final ItemService itemService;
    private final ItemValidator itemValidator;

    public Result<Item> create(Request request) {
        ItemMDC.addOperation("create_item");
        Result<ItemRequest> parsed = itemValidator.validate(request.body());
        if (parsed.hasErrors()) {
            return Result.error(parsed.errors());
        }
        return itemService.create(parsed.data());
    }

    public Result<Item> get(Request request) {
        ItemMDC.addOperation("get_item");
        String id = request.params(":id");
        ItemMDC.addItemId(id);
        return itemService.get(id);
    }

    public Result<Item> update(Request request) {
        ItemMDC.addOperation("update_item");
        String id = request.params(":id");
        ItemMDC.addItemId(id);
        Result<ItemRequest> parsed = itemValidator.validate(request.body());
        if (parsed.hasErrors()) {
            return Result.error(parsed.errors());
        }
        return itemService.update(id, parsed.data());
    }

    public Result<Void> delete(Request request) {
        ItemMDC.addOperation("delete_item");
        String id = request.params(":id");
        ItemMDC.addItemId(id);
        return itemService.delete(id);
    }
}
