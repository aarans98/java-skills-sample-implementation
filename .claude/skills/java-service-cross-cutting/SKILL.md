---
name: java-service-cross-cutting
description: Cross-cutting rules for this Java Spark service - exception and error handling, Logback JSON logging with MDC, wide event request logs, and async MDC propagation. Use when adding error handling or logging.
---

# Java Service Cross-Cutting Concerns

Covers errors and logs, the parts every component touches.
Base package in examples: `com.example.service`.

Read `java-service-scaffold` for wiring and `java-service-components` for component patterns.
For metrics, AspectJ tracking, and tests, read `java-service-metrics-and-tests`.

---

## 1. Exception and error handling

Two channels. Pick by layer.

| Layer | Failure channel | Why |
|---|---|---|
| Service, client, repository, enricher, fetcher | `Result<T>` with `Error` list | Callers branch without try/catch |
| Framework boundary (Spark filter, interceptor halt) | `ServiceException` or `Spark.halt(...)` | Spark needs a throw or a halt to stop the request |
| Everything unexpected | Caught at the boundary → generic 500 | Never leak stack traces to clients |

### Error contract

```java
public record Error(String code, String entity, String cause) {
}
```

`code` is a string code. `entity` names what failed (`"Item"`, `"ITEM_API"`). `cause` is a short reason, never a stack trace.

### ErrorConstants

```java
public final class ErrorConstants {

    private ErrorConstants() {
    }

    public static final String GENERIC_SERVER_ERROR_CODE = "500";
    public static final String GENERIC_SERVER_ERROR = "GENERIC_SERVER_ERROR";
    public static final String MALFORMED_DATA_CODE = "400";
    public static final String FIELD_BLANK_CODE = "422";
}
```

### ErrorUtils (builders)

```java
public final class ErrorUtils {

    private ErrorUtils() {
    }

    public static Error genericError(String cause) {
        return new Error(GENERIC_SERVER_ERROR_CODE, GENERIC_SERVER_ERROR, cause);
    }

    public static Error malformedDataError(String entity, String cause) {
        return new Error(MALFORMED_DATA_CODE, entity, cause);
    }

    public static Error blankFieldError(String entity, String cause) {
        return new Error(FIELD_BLANK_CODE, entity, cause);
    }
}
```

### ServiceException (boundary only)

```java
public class ServiceException extends Exception {

    @Getter
    private final List<Error> errors;

    public ServiceException(List<Error> errors) {
        super(errors != null && !errors.isEmpty()
                ? "Error %s in %s".formatted(errors.getFirst().code(), errors.getFirst().entity())
                : "unknown error occurred");
        this.errors = errors == null ? List.of() : errors;
    }
}
```

Throw it only where a `Result` cannot be returned. Do not throw it from services.

### ErrorHandler (Spark exception mapping)

```java
@RequiredArgsConstructor
public class ErrorHandler {

    private static final Logger logger = LoggerFactory.getLogger(ErrorHandler.class);
    private final HttpMetricsService httpMetricsService;

    public void handleServiceException(ServiceException e, Request request, Response response) {
        logger.debug("Service error: {}", e.getMessage());
        if (!e.getErrors().isEmpty()) {
            ErrorMDC.addError(e.getErrors().getFirst());
        }
        response.status(e.getErrors().isEmpty() ? 500 : 400);
        response.type("application/json");
        response.body(JsonUtil.serialize(GenericResponse.withErrors(e.getErrors())));
        httpMetricsService.onResponse(request, response);
    }

    public void handleGenericException(Exception e, Request request, Response response) {
        ErrorMDC.addExceptionMessage(e.getMessage());
        response.status(500);
        response.type("application/json");
        response.body(JsonUtil.serialize(GenericResponse.withErrors(
                List.of(genericError("Internal server error")))));
        httpMetricsService.trackInternalServerError(request);
    }
}
```

Rules:
- Never put `e.getMessage()` of an unknown exception in the response body. Use a fixed message.
- Set the status before the body. Set `Content-Type` too.
- Write the error into `ErrorMDC` before returning. The wide event line is emitted after the handler, on the same thread, and picks it up.

### Where errors come from

```java
// service layer: return, don't throw
Result<Item> item = itemRepository.get(id);
if (item.hasErrors()) {
    return Result.error(item.getErrors());
}

// client layer: map upstream failure once, at the edge
catch (FeignException e) {
    List<Error> errors = ClientUtil.mapFeignExceptionToErrors(e);
    return Result.error(errors);
}

// interceptor: halt with the standard envelope
Spark.halt(HttpStatus.SC_BAD_REQUEST, JsonUtil.serialize(GenericResponse.withErrors(errors)));
```

Map error codes in one place per upstream (`ClientUtil`). Never map codes inline in services.

---

## 2. Logging

Stack: SLF4J API → Logback → Logstash JSON encoder → stdout.
Every line is JSON. Context comes from MDC, not from string concatenation.

### logback.xml

```xml
<?xml version="1.0" encoding="UTF-8"?>
<configuration scan="true">

    <appender name="STDOUT" class="ch.qos.logback.core.ConsoleAppender">
        <encoder class="net.logstash.logback.encoder.LogstashEncoder">
            <jsonGeneratorDecorator class="net.logstash.logback.mask.MaskingJsonGeneratorDecorator">
                <paths>${MASKING_FIELDS}</paths>
            </jsonGeneratorDecorator>
        </encoder>
    </appender>

    <logger name="com.example.service" level="${LOG_LEVEL:-INFO}" additivity="false">
        <appender-ref ref="STDOUT"/>
    </logger>

    <root level="${ROOT_LOG_LEVEL:-INFO}">
        <appender-ref ref="STDOUT"/>
    </root>
</configuration>
```

Rules:
- Log level from env: `LOG_LEVEL`, `ROOT_LOG_LEVEL`. Default `INFO`.
- Noisy libraries get their own level env var (`KAFKA_NETWORK_CLIENT_LOG_LEVEL=ERROR`).
- `MASKING_FIELDS` lists JSON paths to mask (tokens, phone numbers, emails).

### MDC helpers (one class per context)

The class is chosen by the context that owns the value, not by the field:
- Each context has one class in `logging/mdc/`: request, response, user, device, error, upstream, and each domain.
- Add a field as a static method on the existing class for its context. Do not create a class per field.
- Create a new class only for a new context. If no existing context fits, ask before creating one.
- Class is `public final`, has a private constructor, and exposes static `add<Field>` methods. No instance state.
- Keys are `snake_case` and live in `private static final String` constants inside the class.
- Every write goes through `MDCPutUtil.put`, which removes the key when the value is blank.
- `MDCPutUtil` lives in `logging/`. Context classes live in `logging/mdc/`.

Sample: `ItemMDC` in `personal_project/java-service-skills-test`, wired in `ItemController`.

```java
public final class MDCPutUtil {

    private MDCPutUtil() {
    }

    public static void put(String key, String value) {
        if (StringUtils.isBlank(value)) {
            MDC.remove(key);
            return;
        }
        MDC.put(key, value);
    }
}
```

```java
public final class ItemMDC {

    private static final String OPERATION = "operation";
    private static final String ITEM_ID = "item_id";

    private ItemMDC() {
    }

    public static void addOperation(String operation) {
        MDCPutUtil.put(OPERATION, operation);
    }

    public static void addItemId(String itemId) {
        MDCPutUtil.put(ITEM_ID, itemId);
    }
}
```

```java
public final class UpstreamMdc {

    private UpstreamMdc() {
    }

    public static void logUpstreamLatency(long durationMs, String upstream) {
        MDCPutUtil.put("upstream_%s_latency".formatted(upstream), String.valueOf(durationMs));
    }

    public static void logUpstreamError(Error error, String upstream) {
        MDCPutUtil.put("upstream_%s_error_code".formatted(upstream), error.code());
        MDCPutUtil.put("upstream_%s_error_entity".formatted(upstream), error.entity());
        MDCPutUtil.put("upstream_%s_error_cause".formatted(upstream), error.cause());
    }
}
```

Standard MDC groups:

| Class | Keys (examples) | Set by |
|---|---|---|
| `RequestMDC` | `http_method`, `http_path`, `user_agent` | wide event filter |
| `ResponseMdc` | `http_status`, `duration_ms` | wide event filter |
| `UserMDC` | `user_id`, `country_code` | controller |
| `DeviceInfoMDC` | `platform`, `app_version`, `app_id` | controller |
| `ErrorMDC` | `error_code`, `error_entity`, `exception_message`, `exception_stack_trace` | error handler |
| `UpstreamMdc` | `upstream_<name>_latency`, `upstream_<name>_error_*` | client wrappers and aspect |
| domain MDCs | `<domain>` fields | controller / service |

Rules:
- Set MDC once, close to where the value is known. Do not set it in every helper.
- Log messages are short and static. Put variables in MDC, not in the message.
- Never log secrets, tokens, or full PII. Mask them in `MASKING_FIELDS`.

### Wide event request log

One structured line per request, emitted last. It carries the request, response, duration, and any error fields the handlers put in MDC.

Implemented as `interceptors/WideEventFilter`. The class and wiring are in `java-service-scaffold` section 6a. Do not add a second per-request summary logger.

Rules:
- Register the filter's `before` first and its `afterAfter` last, so the line includes everything the request set.
- Skip `/ping` and `HEAD`. Health checks run every few seconds.
- Never log request or response bodies. They carry PII and secrets.
- Message is always `"request completed"`. Outcome is the level: `ERROR` for status `>= 500`, `INFO` otherwise. Use MDC for everything else. This keeps log search simple.
- Clear MDC in the filter's `after`. Threads are pooled.

### Correlation and request context

- Every request has a `correlation_id`. Read it from the `Correlation-ID` header, then `debug-id`. If both are missing, generate a UUID. The wide event filter does this.
- Return it in the `Correlation-ID` response header so clients can quote it.
- MDC is cleared by the wide event filter in `afterAfter`. Threads are pooled. Leftover values leak into the next request.

### Async work keeps MDC

Plain executors drop MDC. Wrap them:

```java
public class MdcContextExecutor {

    private final ExecutorService delegate;

    public MdcContextExecutor(ExecutorService delegate) {
        this.delegate = delegate;
    }

    public <T> Supplier<T> wrapSupplier(Supplier<T> supplier) {
        Map<String, String> context = MDC.getCopyOfContextMap();
        return () -> {
            try {
                if (context != null) {
                    MDC.setContextMap(context);
                }
                return supplier.get();
            } finally {
                MDC.clear();
            }
        };
    }

    public ExecutorService getDelegate() {
        return delegate;
    }
}
```

Use `CompletableFuture.supplyAsync(mdcContextExecutor.wrapSupplier(...), mdcContextExecutor.getDelegate())`.

## 3. Checklist

- [ ] Services return `Result`. Only boundaries throw.
- [ ] Error bodies use fixed messages. No stack traces to clients.
- [ ] Every log line is JSON through Logback. No `System.out`.
- [ ] Domain MDC class exists for each new domain. Keys are `snake_case`.
- [ ] Async tasks use `MdcContextExecutor`.
- [ ] `MDC.clear()` runs in `afterAfter` for every request.
- [ ] No secrets in logs. Sensitive fields listed in `MASKING_FIELDS`.
