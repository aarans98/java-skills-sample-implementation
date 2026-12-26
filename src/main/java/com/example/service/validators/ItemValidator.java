package com.example.service.validators;

import com.example.service.contracts.ItemRequest;
import com.example.service.model.Result;
import com.example.service.utils.ErrorUtils;
import com.example.service.utils.JsonUtil;
import com.google.gson.JsonSyntaxException;
import org.apache.commons.lang3.StringUtils;

public class ItemValidator {

    private static final String ENTITY = "Item";

    public Result<ItemRequest> validate(String body) {
        if (StringUtils.isBlank(body)) {
            return Result.withError(ErrorUtils.malformedDataError(ENTITY, "BODY_MISSING"));
        }

        ItemRequest request;
        try {
            request = JsonUtil.deserialize(body, ItemRequest.class);
        } catch (JsonSyntaxException e) {
            return Result.withError(ErrorUtils.malformedDataError(ENTITY, "INVALID_JSON"));
        }

        if (request == null || StringUtils.isBlank(request.name())) {
            return Result.withError(ErrorUtils.malformedDataError(ENTITY, "NAME_CANNOT_BE_BLANK"));
        }
        return Result.success(request);
    }
}
