---
name: java-service-support
description: Shared building blocks in this Java Spark service - Gson factory and JSON utils, JSON schema validators, utils classes, RequestContext, constants split by purpose, and interim pipeline models. Use when adding a helper, constant, schema, or pipeline model.
---

# Java Service Support

Shared code that many components use. Keep it small and single-purpose.
Base package in examples: `com.example.service`.

Read `java-service-components` for how these pieces are used in controllers and services.

---

## 1. JSON utilities and serialization

One place for Gson. Do not call `new Gson()` in random classes.

```java
public final class GsonFactory {

    private static final Gson GSON = new GsonBuilder()
            .setDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX")
            .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
            .registerTypeAdapter(OffsetDateTime.class, new OffsetDateTimeSerializer())
            .registerTypeAdapter(Instant.class, new InstantSerializer())
            .create();

    private GsonFactory() {
    }

    public static Gson getGson() {
        return GSON;
    }
}
```

`JsonUtil` wraps `serialize` and `deserialize` for the common case. Use `toJsonElement` when building JSON in code.

Rules:
- Snake_case on the wire. Use `FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES`.
- Date and time formats are set once, in the factory.
- Feign clients that call a camelCase API use a second `Gson` with no naming policy.


---

## 2. Validators (JSON schema)

Validate raw JSON before parsing. Keep schemas in `src/main/resources/schemas/`.

```java
public class ItemValidator {

    private static final String SCHEMA_FILE = "item_schema.json";
    private final Schema schema;
    private final JsonSchemaValidator jsonSchemaValidator;

    public ItemValidator(JsonSchemaValidator jsonSchemaValidator) {
        this.jsonSchemaValidator = jsonSchemaValidator;
        this.schema = SchemaLoader.builder()
                .schemaJson(new JSONObject(new JSONTokener(getClass().getResourceAsStream("/schemas/" + SCHEMA_FILE))))
                .build()
                .load()
                .build();
    }

    public ValidationResult validate(String jsonBody) {
        return jsonSchemaValidator.validate(schema, jsonBody);
    }
}
```

`JsonSchemaValidator` turns a schema failure into a `ValidationResult` with an error list. Map keywords like `required` to a "field missing" code and everything else to "malformed data".

Non-JSON validators (for protobuf or plain fields) are plain classes with `boolean isValid(T event)`.


---

## 3. Utils

Utils are `final` classes with a private constructor and static methods.

| Util | Purpose |
|---|---|
| `JsonUtil` | serialize / deserialize |
| `RequestContext` | per-request values (correlation id, user id, locale) |
| `RequestContextInterceptor` | sets correlation and request id headers |
| `ErrorUtils` | builds `Error` for common cases (generic, malformed, blank field) |
| `ClientUtil` | maps `FeignException` to `Error` list |
| `MdcContextExecutor` | runs async tasks with a copy of MDC |
| `MetricUtil` | small helpers for metric tags |

`RequestContext` pattern (MDC-backed, cleared after each request):

```java
public final class RequestContext {

    private static final String CORRELATION_ID = "debug-id";
    private static final String USER_ID = "user_id";

    private RequestContext() {
    }

    public static void setCorrelationId(String value) {
        MDC.put(CORRELATION_ID, StringUtils.isBlank(value) ? UUID.randomUUID().toString() : value);
    }

    public static String getDebugId() {
        return MDC.get(CORRELATION_ID);
    }

    public static void setUserId(String userId) {
        MDC.put(USER_ID, userId);
    }

    public static String getUserId() {
        return MDC.get(USER_ID);
    }

    public static void clear() {
        MDC.clear();
    }
}
```

Each `Utils` class does one thing. If a helper grows past three concerns, split it.

---

## 4. Constants

Split constants by purpose. Never mix config keys with metric names.

| File | Holds |
|---|---|
| `ConfigConstants` | every env key name |
| `AppConstants` | app-wide literals: context names, attribute keys, defaults |
| `MetricConstants` | StatsD metric names |
| `InstrumentationConstants` | tag keys (`service`, `method`, `status_code`) |
| `ErrorConstants` | error codes and entity names |

Pattern:

```java
public final class AppConstants {

    private AppConstants() {
    }

    public static final String CONTEXT_CREATE_ITEM = "create_item";
    public static final long DEFAULT_TIMEOUT_MS = 2000L;
}
```

---

## 5. Interim models (pipeline state)

Interim models carry state between pipeline steps. They are not API contracts.

```java
@Data
@Builder(toBuilder = true)
public class EnrichedRequest {
    private ItemRequest request;
    private List<Experiment> experiments;
    private Profile profile;
}
```

Rules:
- Put them in `interimmodels/`.
- Never send them over HTTP or Kafka. Convert to a contract first.
- Fetch results wrap `Result<T>` with status and duration: `FetchResult<T>`.
