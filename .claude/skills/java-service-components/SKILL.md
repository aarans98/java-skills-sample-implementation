---
name: java-service-components
description: How to write each component in this Java Spark service - controller, service, enricher pipeline, fetcher, Feign client and factory, Redis repository, validator, Result model, DTO contracts, mapper, interceptor, Kafka publisher, utils. Use when adding or reviewing a component.
---

# Java Service Components

Each component has one job. Components talk through constructors and `Result<T>`.
Base package in examples: `com.example.service`.

Read `java-service-scaffold` first for folder layout and wiring.
For outbound clients, Redis, and Kafka, read `java-service-integrations`.
For JSON, validators, utils, and constants, read `java-service-support`.
For errors, logging, and metrics, read `java-service-cross-cutting`.

---

## 1. Request flow

```
HTTP request
  → Interceptor (set user / correlation id)
  → Controller (validate, parse, set MDC)
  → Service (orchestrate)
      → Enricher chain (pre-fetch)
      → Fetchers (parallel upstream calls)
      → Enricher chain (post-fetch)
      → Mapper / merger
      → Publisher (async event)
  → Transformer (wrap in response envelope)
  → HTTP response
```

Every step returns `Result<T>`. Only the controller and `ErrorHandler` touch HTTP.

---

## 2. Result<T> (the core return type)

Service methods return `Result<T>`, never throw for business errors.

```java
package com.example.service.model;

import com.example.service.contracts.Error;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;

import java.util.Collections;
import java.util.List;

@Getter
@EqualsAndHashCode
@ToString
public class Result<T> {

    private final List<Error> errors;
    private final T data;

    public Result(T data) {
        this(Collections.emptyList(), data);
    }

    public Result(List<Error> errors, T data) {
        this.errors = errors;
        this.data = data;
    }

    public static <T> Result<T> success(T data) {
        return new Result<>(data);
    }

    public static <T> Result<T> success() {
        return new Result<>(null);
    }

    public static <T> Result<T> error(List<Error> errors) {
        return new Result<>(errors, null);
    }

    public static <T> Result<T> withError(Error error) {
        return new Result<>(List.of(error), null);
    }

    public boolean hasErrors() {
        return errors != null && !errors.isEmpty();
    }
}
```

`Error` is a plain record (see section 7). If your org has a shared error type, use it here instead.

Rules:
- `hasErrors()` is the only check callers use. Do not compare `errors` to null.
- Return `Result.error(...)` on known failures. Return `Result.success(...)` on success.
- Use `Result.success()` (no arg) for `Void` results.

---

## 3. Controller

Controllers parse input, set MDC context, call one service, and return `Result<T>`.
Spark calls them through `HttpResponseTransformer` (see section 8).

Rules:
- Method signature: `Result<T> method(spark.Request request)`.
- Validate the raw body first. Return early on failure.
- No business logic. No Redis or HTTP calls.
- Set MDC fields near the top of the method.

```java
package com.example.service.controller;

import com.example.service.contracts.ItemRequest;
import com.example.service.contracts.ItemResponse;
import com.example.service.logging.mdc.ItemMDC;
import com.example.service.model.Result;
import com.example.service.model.ValidationResult;
import com.example.service.service.ItemService;
import com.example.service.utils.JsonUtil;
import com.example.service.utils.RequestContext;
import com.example.service.validators.ItemValidator;
import lombok.AllArgsConstructor;
import spark.Request;

@AllArgsConstructor
public class ItemController {

    private final ItemService itemService;
    private final ItemValidator itemValidator;

    public Result<ItemResponse> create(Request request) {
        ItemMDC.addOperation("create_item");
        String body = request.body();

        ValidationResult validation = itemValidator.validate(body);
        if (!validation.isSuccess()) {
            return Result.error(validation.getValidationError().errors());
        }

        ItemRequest itemRequest = JsonUtil.deserialize(body, ItemRequest.class)
                .toBuilder()
                .userId(RequestContext.getUserId())
                .build();
        ItemMDC.addItemId(itemRequest.getItemId());

        return itemService.create(itemRequest);
    }
}
```

Route handlers that take a path param: use `request.params(":id")`.

---

## 4. Service

Services hold business logic. They coordinate clients, repositories, and pipelines.

Rules:
- Constructor-inject everything. Use `@RequiredArgsConstructor`.
- Logger: `private final Logger logger = LoggerFactory.getLogger(ItemService.class);` or `@Slf4j`.
- Catch failures from dependencies and turn them into `Result.error`.
- Use `Optional.ofNullable(list).orElse(Collections.emptyList())` for nullable lists.
- Long steps get a `logger.debug` before and an error log on failure.

```java
@RequiredArgsConstructor
public class ItemService {

    private final Logger logger = LoggerFactory.getLogger(ItemService.class);
    private final ItemRepository itemRepository;
    private final ItemApiClient itemApiClient;

    public Result<ItemResponse> create(ItemRequest request) {
        Result<ItemResponse> upstream = itemApiClient.createItem(request);
        if (upstream.hasErrors()) {
            logger.error("Upstream create failed: {}", upstream.getErrors());
            return Result.error(upstream.getErrors());
        }
        return Result.success(upstream.getData());
    }
}
```

---

## 5. Enricher pipeline

Enrichers add data to a model in ordered steps. A chain runs them one by one.
Stop on the first error.

Interface:

```java
package com.example.service.enrichers;

public interface Enricher<T> {
    boolean check(T data);          // skip the step when false
    Result<T> enrich(T data);
}
```

Facade (runs the chain, adds MDC per step, stops on error):

```java
public class EnricherFacade<T> {

    private final List<Enricher<T>> enrichers;

    public EnricherFacade(List<Enricher<T>> enrichers) {
        this.enrichers = enrichers;
    }

    public Result<T> enrich(T object) {
        Result<T> result = new Result<>(object);
        for (Enricher<T> enricher : enrichers) {
            String name = enricher.getClass().getSimpleName();
            try (MDC.MDCCloseable ignored = MDC.putCloseable("enricher", name)) {
                if (enricher.check(result.getData())) {
                    result = enricher.enrich(result.getData());
                }
                if (result.hasErrors()) {
                    return Result.error(result.getErrors());
                }
            }
        }
        return result;
    }
}
```

Example enricher (external call that may fail without stopping the request):

```java
@Slf4j
@RequiredArgsConstructor
public class ProfileEnricher implements Enricher<EnrichedRequest> {

    private final ProfileClient profileClient;

    @Override
    public boolean check(EnrichedRequest request) {
        return request.getUserId() != null;
    }

    @Override
    public Result<EnrichedRequest> enrich(EnrichedRequest request) {
        Result<Profile> profile = profileClient.getProfile(request.getUserId());
        if (profile.hasErrors()) {
            log.error("Profile lookup failed, continuing without it: {}", profile.getErrors());
            return Result.success(request);
        }
        request.setProfile(profile.getData());
        return Result.success(request);
    }
}
```

Choose the failure mode on purpose:
- Required data → return `Result.error(...)`. The chain stops.
- Optional data → log and return `Result.success(request)`. The request continues.

Order matters. Put steps that produce data before steps that read it.
Response enrichers take a pair when they need the original request: `Pair<Request, Response>`.

---

## 6. Fetchers (parallel data sources)

Use fetchers when a service calls several upstreams at once.

```java
public interface Fetcher<I, O> {
    String getName();
    boolean isCritical();              // critical = wait inline; non-critical = async with timeout
    boolean shouldFetch(I input);
    Result<O> fetch(I input);
    long getTimeoutMs();
}
```

Implementation rules:
- `getName()` is a stable constant. It becomes a metric tag.
- `getTimeoutMs()` reads from config with a default.
- `fetch` never throws for expected errors. Return `Result.error`.

Orchestrator rules:
- Critical fetchers run inline. A failure fails the request.
- Non-critical fetchers run on a pool with `MdcContextExecutor`. On timeout, cancel and return a timeout result.
- Record `success`, `timeout`, `error`, and `skipped` metrics per fetcher name.

---

## 7. Contracts (API DTOs)

Contracts are plain data. Use Lombok.

```java
@Data
@Builder(toBuilder = true)
public class ItemRequest {
    private String itemId;
    private String userId;
    private String countryCode;
    private List<String> tags;
}
```

Error contract:

```java
public record Error(String code, String entity, String cause) {
}
```

Response envelope (used by `HttpResponseTransformer`):

```java
public class GenericResponse<T> {

    @Getter private final boolean success;
    @Getter private final T data;
    private final List<Error> errors;

    public GenericResponse(T data) {
        this.success = true;
        this.data = data;
        this.errors = null;
    }

    public GenericResponse(boolean success, T data, List<Error> errors) {
        this.success = success;
        this.data = data;
        this.errors = errors;
    }

    public static <T> GenericResponse<T> withErrors(List<Error> errors) {
        return new GenericResponse<>(false, null, errors);
    }
}
```

Field naming: the JSON layer uses `LOWER_CASE_WITH_UNDERSCORES` (see `java-service-support`). Java fields stay camelCase.

---

## 8. Response transformer and mapper

`HttpResponseTransformer` turns a `Result<T>` into a `GenericResponse` and sets the HTTP status.

```java
@RequiredArgsConstructor
public class HttpResponseTransformer {

    private final ProtobufResponseMapper protobufMapper;

    public <T> spark.Route transform(Route<T> route) {
        return (request, response) -> {
            Result<T> result = route.handle(request);
            Object data = protobufMapper.clean(result.getData());
            if (result.hasErrors()) {
                boolean serverError = GENERIC_SERVER_ERROR_CODE.equals(result.getErrors().getFirst().code());
                response.status(serverError ? 500 : 400);
                return new GenericResponse<>(false, data, result.getErrors());
            }
            return new GenericResponse<>(data);
        };
    }

    @FunctionalInterface
    public interface Route<T> {
        Result<T> handle(Request request);
    }
}
```

Status rule: a generic server error maps to 500. Everything else maps to 400 unless the upstream says otherwise.

Mapper rule: `XxxMapper` classes are static utilities. They convert between internal models, DTOs, and protobuf. No I/O.

```java
public final class ItemMapper {
    private ItemMapper() {
    }

    public static ItemResponse toResponse(ItemRecord record) {
        return ItemResponse.builder()
                .itemId(record.getId())
                .title(record.getTitle())
                .build();
    }
}
```

---

## 9. Interceptor (request filter)

Interceptors set user or request context before the controller runs.

```java
@RequiredArgsConstructor
public class UserIdRequestContextInterceptor {

    private static final String HEADER_ACCOUNT_ID = "account-id";
    private final IdentityClient identityClient;

    public void setUserId(Request request, Response response) {
        String accountId = request.headers(HEADER_ACCOUNT_ID);
        if (StringUtils.isBlank(accountId)) {
            Spark.halt(HttpStatus.SC_BAD_REQUEST, JsonUtil.serialize(
                    GenericResponse.withErrors(List.of(new Error("400", "account-id", "FIELD_CANNOT_BE_BLANK")))));
        }
        Result<UserIdentifier> identity = identityClient.getUserId(accountId);
        if (identity.hasErrors()) {
            Spark.halt(HttpStatus.SC_BAD_REQUEST, JsonUtil.serialize(GenericResponse.withErrors(identity.getErrors())));
        }
        RequestContext.setUserId(identity.getData().getUserId());
    }
}
```

Rules:
- Halt early with `Spark.halt(...)`. Always send a body in the standard envelope.
- Set context in `RequestContext`, not in a request attribute, so downstream code reads it the same way.

---
## 10. Component checklist

Before merging a new component, confirm:
- [ ] Constructor-injected. No `new` of other services inside the class.
- [ ] Returns `Result<T>` for business and upstream failures.
- [ ] No raw `Exception` leaks past the service layer.
- [ ] Config keys are in `ConfigConstants`. No hardcoded URLs, timeouts, or tokens.
- [ ] MDC fields set for the domain. Logs include them.
- [ ] Metrics recorded for success and failure.
- [ ] Factory method exists if the component builds a third-party object.
- [ ] Unit test per public method, mocks for dependencies, WireMock for HTTP.
