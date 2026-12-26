---
name: java-service-metrics-and-tests
description: Metrics and test rules for this Java Spark service - StatsD and Prometheus setup, InstrumentationService, HTTP metrics filter, AspectJ annotation tracking for external calls, and JUnit, Mockito, and WireMock test conventions. Use when adding metrics or writing tests.
---

# Java Service Metrics and Tests

Metrics go through `InstrumentationService`. Tests follow the same layout as main code.
Base package in examples: `com.example.service`.

Read `java-service-cross-cutting` for error and logging rules.
Read `java-service-integrations` for the Feign client and Redis repository these tests target.

---

## 1. Metrics

Two systems run side by side:
- **StatsD** (`com.timgroup.statsd.StatsDClient`) for counters and timers that go to the metrics agent.
- **Micrometer + Prometheus** for JVM metrics and the `/actuator/prometheus` scrape endpoint.

### Naming

| Kind | Pattern | Example |
|---|---|---|
| Counter (request) | `http.requests.total` | total per route |
| Counter (outcome) | `http.requests.success` / `.failure` | with `status_code` tag |
| Timer | `http.requests.resp_time_ms` | per route + method + status |
| External call | `external_service_latency` | tags `external_service`, `external_method` |
| Domain event | `<domain>_<event>_<outcome>` | `kafka_analytics_success` |

Tags are `key:value` strings. Keep cardinality low: route templates, not raw paths. Never tag with user ids.

### Constants

```java
public final class MetricConstants {

    private MetricConstants() {
    }

    public static final String ITEM_API_SUCCESS = "external.item_api_success";
    public static final String ITEM_API_FAILURE = "external.item_api_failure";
    public static final String KAFKA_PUBLISH_SUCCESS = "kafka_publish_success";
    public static final String KAFKA_PUBLISH_FAILURE = "kafka_publish_failure";
    public static final String REDIS_EXCEPTION_COUNTER = "redis.connection.exception.error";
}
```

### InstrumentationService (single metrics entry point)

Other classes call `InstrumentationService`, never `StatsDClient` directly.
That keeps tag names in one place.

```java
public record InstrumentationService(StatsDClient statsDClient, String appName) {

    private static final String SERVICE_TAG = "service:%s";
    private static final String METHOD_TAG = "method:%s";
    private static final String URI_TAG = "uri:%s";
    private static final String STATUS_TAG = "status_code:%s";
    private static final String ERROR_CODE_TAG = "error_code:%s";
    private static final String EXTERNAL_SERVICE_TAG = "external_service:%s";
    private static final String EXTERNAL_METHOD_TAG = "external_method:%s";

    public void incrementRequestCounter(String httpMethod, String uri) {
        statsDClient.increment("http.requests.total",
                SERVICE_TAG.formatted(appName), METHOD_TAG.formatted(httpMethod), URI_TAG.formatted(uri));
    }

    public void incrementFailureCounter(String httpMethod, String uri, int status, String errorCode) {
        statsDClient.increment("http.requests.failure",
                SERVICE_TAG.formatted(appName), METHOD_TAG.formatted(httpMethod),
                URI_TAG.formatted(uri), STATUS_TAG.formatted(status), ERROR_CODE_TAG.formatted(errorCode));
    }

    public void trackResponseTime(String httpMethod, long ms, String uri, int status) {
        statsDClient.recordExecutionTime("http.requests.resp_time_ms", ms,
                SERVICE_TAG.formatted(appName), METHOD_TAG.formatted(httpMethod),
                URI_TAG.formatted(uri), STATUS_TAG.formatted(status));
    }

    public void incrementExternalSuccessCounter(String metric, String method) {
        statsDClient.increment(metric, SERVICE_TAG.formatted(appName), METHOD_TAG.formatted(method));
    }

    public void incrementExternalFailureCounter(String metric, String method, String errorCode) {
        statsDClient.increment(metric, SERVICE_TAG.formatted(appName),
                METHOD_TAG.formatted(method), ERROR_CODE_TAG.formatted(errorCode));
    }

    public void recordExternalLatency(String externalService, String method, long ms) {
        statsDClient.time("external_service_latency", ms,
                EXTERNAL_SERVICE_TAG.formatted(externalService), EXTERNAL_METHOD_TAG.formatted(method));
    }

    public void increment(String metric, String... tags) {
        statsDClient.increment(metric, tags);
    }
}
```

### HTTP metrics filter

`HttpMetricsService.trace(route)` wraps each route. It counts the request, times it, and records failures, including `HaltException` from interceptors.

```java
public Route trace(Route route) {
    return (request, response) -> {
        StopWatch watch = StopWatch.createStarted();
        String uri = RequestHelper.getUriFragment(request);
        String method = request.requestMethod();
        request.attribute(MATCHED_PATH_ATTR, uri);
        instrumentationService.incrementRequestCounter(method, uri);
        try {
            return route.handle(request, response);
        } catch (HaltException e) {
            trackFailure(uri, method, e.statusCode(), e.body());
            throw e;
        } finally {
            watch.stop();
            instrumentationService.trackResponseTime(method, watch.getTime(TimeUnit.MILLISECONDS), uri, response.status());
        }
    };
}
```

Wire it in `Server.start()` for every business route (see scaffold skill).

### Prometheus endpoint

Registry setup happens in a factory (`MetricsFactory`):

```java
public static PrometheusMeterRegistry buildPrometheusMeterRegistry(AppConfig config, String appName) {
    PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
    registry.config().commonTags(
            "env", config.getString("APP_ENVIRONMENT"),
            "service", config.getString("APP_NAME", appName),
            "app_pod_id", config.getString("APP_NODE_ID"));
    Metrics.addRegistry(registry);
    new JvmMemoryMetrics().bindTo(registry);
    new JvmGcMetrics().bindTo(registry);
    new JvmThreadMetrics().bindTo(registry);
    new ProcessorMetrics().bindTo(registry);
    return registry;
}
```

Expose it in `Server`:

```java
get("/actuator/prometheus", (request, response) -> {
    response.type("text/plain; version=0.0.4; charset=utf-8");
    response.header("Cache-Control", "no-store, max-age=0");
    return prometheusMeterRegistry.scrape();
}, Object::toString);
```

### Circuit breaker metrics

Resilience4j circuit breakers bind to the global Micrometer registry in `CircuitBreakerFactory`. Every breaker gets a name = upstream name. Config keys are `<PREFIX>_CIRCUIT_BREAKER_*`.

---

## 2. Annotation-driven tracking (AspectJ)

Use an annotation when the same metric applies to many methods. Use `InstrumentationService` for one-off metrics.

Annotation:

```java
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface TrackExternalCall {
    String serviceName();
    String methodName() default "";
}
```

Aspect:

```java
@Aspect
public class TrackExternalCallAspect {

    private static volatile InstrumentationService instrumentationService;

    public static synchronized void setInstrumentationService(InstrumentationService service) {
        instrumentationService = service;
    }

    @Around("@annotation(trackExternalCall)")
    public Object track(ProceedingJoinPoint joinPoint, TrackExternalCall trackExternalCall) throws Throwable {
        InstrumentationService service = instrumentationService;
        if (service == null) {
            return joinPoint.proceed();
        }
        long start = System.nanoTime();
        try {
            return joinPoint.proceed();
        } finally {
            long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            UpstreamMdc.logUpstreamLatency(ms, trackExternalCall.serviceName());
            String method = trackExternalCall.methodName().isEmpty()
                    ? ((MethodSignature) joinPoint.getSignature()).getMethod().getName()
                    : trackExternalCall.methodName();
            service.recordExternalLatency(trackExternalCall.serviceName(), method, ms);
        }
    }
}
```

Usage:

```java
@TrackExternalCall(serviceName = "item_api", methodName = "search")
public Result<ItemSearchResponse> search(ItemSearchRequest request) { ... }
```

Rules:
- Aspects are static-configured. The factory calls `setInstrumentationService(...)` once at startup.
- Weaving is compile-time through the AspectJ post-compile plugin. Nothing else to configure.
- The aspect never changes the return value or swallows exceptions.

---

## 3. Testing

### Layout

- Mirror `src/main/java` packages under `src/test/java`.
- Shared builders live in `testdata/` (e.g., `TestData`, `TestConstants`).
- Request and response fixtures live in `src/test/resources/requests/` and `responses/`.

### Rules

- JUnit 5 + Mockito. Use `@ExtendWith(MockitoExtension.class)`.
- Test names: `method_shouldExpected_whenCondition`.
- Test both paths: success and each error branch.
- Group related tests with `@Nested`.
- Use real objects for value types (`Result`, DTOs). Mock only collaborators.
- Coverage gate: 95% JaCoCo. Excluded: `factory`, `Main`, `Server`, `contracts`, `constants`, `annotations`.

### Controller test

```java
@ExtendWith(MockitoExtension.class)
class ItemControllerTest {

    @Mock private ItemService itemService;
    @Mock private ItemValidator itemValidator;
    @Mock private Request sparkRequest;

    private ItemController controller;

    @BeforeEach
    void setUp() {
        controller = new ItemController(itemService, itemValidator);
    }

    @Test
    void create_shouldReturnSuccess_whenValidRequestAndServiceSucceeds() {
        String body = "{\"item_id\":\"abc\"}";
        when(sparkRequest.body()).thenReturn(body);
        when(itemValidator.validate(body)).thenReturn(ValidationResult.success());
        when(itemService.create(any())).thenReturn(Result.success(TestData.createItemResponse()));

        Result<ItemResponse> result = controller.create(sparkRequest);

        assertFalse(result.hasErrors());
        verify(itemService).create(any(ItemRequest.class));
    }

    @Test
    void create_shouldReturnError_whenValidationFails() {
        String body = "{bad";
        when(sparkRequest.body()).thenReturn(body);
        when(itemValidator.validate(body)).thenReturn(new ValidationResult(
                new ValidationError(List.of(TestData.malformedError()), "bad json")));

        Result<ItemResponse> result = controller.create(sparkRequest);

        assertTrue(result.hasErrors());
        verifyNoInteractions(itemService);
    }
}
```

### Repository test (mock the pool)

```java
@Nested
class GetTest {

    @Test
    void get_shouldReturnValue_whenKeyExists() {
        when(redisPoolManager.withRedis(any())).thenAnswer(invocation -> {
            Function<Jedis, Result<String>> fn = invocation.getArgument(0);
            when(jedis.get("k")).thenReturn("v");
            return fn.apply(jedis);
        });

        Result<String> result = repository.get("k");

        assertEquals("v", result.getData());
        verifyNoInteractions(statsDClient);
    }
}
```

### Repository test (mock Jdbi and DBInterface)

```java
@ExtendWith(MockitoExtension.class)
class ItemRepositoryTest {

    @Mock
    private Jdbi jdbi;
    @Mock
    private ItemDBInterface itemDB;

    private ItemRepository repository;

    @BeforeEach
    void setUp() {
        when(jdbi.onDemand(ItemDBInterface.class)).thenReturn(itemDB);
        repository = new ItemRepository(jdbi);
    }

    @Test
    void deleteById_shouldReturnTrue_whenRowDeleted() {
        when(itemDB.deleteById("1")).thenReturn(1);

        assertTrue(repository.deleteById("1"));
    }

    @Test
    void deleteById_shouldRethrow_whenDbFails() {
        doThrow(new IllegalStateException("db down")).when(itemDB).deleteById("1");

        assertThrows(IllegalStateException.class, () -> repository.deleteById("1"));
    }
}
```

### Client test (WireMock + env vars)

```java
class ItemApiClientTest {

    private static WireMockServer wireMock;
    private static ItemApiClient client;

    @BeforeAll
    static void startServer() throws Exception {
        wireMock = new WireMockServer(wireMockConfig().dynamicPort());
        wireMock.start();

        withEnvironmentVariable("ITEM_API_BASE_URL", wireMock.baseUrl()).execute(() -> {
            AppConfig config = AppConfig.fromEnv(Collections.emptySet());
            client = new ItemApiClient(
                    ItemApiFactory.makeItemApi(new MetricRegistry(), config),
                    mock(InstrumentationService.class));
        });
    }

    @AfterAll
    static void stopServer() {
        wireMock.stop();
    }

    @Test
    void search_shouldMapUpstreamError_when500() {
        wireMock.stubFor(post(urlPathEqualTo("/v1/items/search")).willReturn(aResponse().withStatus(500)));

        Result<ItemSearchResponse> result = client.search(TestData.searchRequest());

        assertTrue(result.hasErrors());
        assertEquals(GENERIC_SERVER_ERROR_CODE, result.getErrors().getFirst().code());
    }
}
```

Rules:
- Use `dynamicPort()` so tests never collide.
- Stub env vars with `system-stubs` (`withEnvironmentVariable`). Never edit real env.
- Verify metrics calls with `verify(instrumentationService)...` when the metric is part of the behavior.

### Integration tests (mock server)

Place them in `src/test/java/.../integration/`, named `<Feature>ApiIntegrationTest`. They run the real HTTP stack (real `Server`, Spark routes, filters, controllers, services, validators) against a mock server. Repositories and the cache are Mockito mocks. `MockServerFactory` only creates the mocks and wires the server; it has no stubs. Each test stubs the calls it needs (for example, `cache.get` must return a `Result` on every GET path, or the service throws on a null). No Docker, no database, no Redis.

Mock server factory:
- One `MockServerFactory` per service in `src/test/java/.../integration/`. It is the test twin of `ServerFactory`: it builds the same object graph and returns a `Server`.
- Boundary mocks are `public static` fields, so tests can stub and `verify` them.
- `createServer(int port)` builds the mocks and returns a `Server`. It never stubs. Tests own their stubs.

Deciding how each dependency is built:
- Boundary: anything that talks to a system outside the process (database, cache, Jedis pool, gRPC or HTTP upstream, Kafka producer, connection pool). Mock it. Create `mock(Type.class)` in `createServer` and expose it as a `public static` field.
- Logic: anything that only computes, validates, maps, or routes (services, validators, controllers, transformers, filters with no I/O). Construct the real class with `new` and pass its dependencies. Do not mock it. A mocked service skips the code the integration test exists to exercise.
- Lifecycle infrastructure the `Server` closes on stop (for example the `HikariDataSource`): `mock(Type.class)`, so nothing opens a real connection. `Server.stopServer()` then calls a no-op close.

Adding a new class to `ServerFactory`:
1. Ask whether the new class is a boundary or logic. Use the rules above.
2. Boundary: add a `public static` mock field, assign `mock(Type.class)` in `createServer`, and pass that field at the same constructor position `ServerFactory` uses.
3. Logic: construct it in `createServer` with `new`, passing its own dependencies (mocks for its boundaries, real objects for the rest).
4. Keep argument order and the graph identical to `ServerFactory`. A class wired in one factory but missing from the other is a bug, so change both in the same commit.

Stubbing defaults (why each test must stub what it uses):
- Unstubbed mocks return `null` for objects, `Optional.empty()` for `Optional`, `false` for `boolean`, and `0` for numbers.
- A method returning `Result<T>` must be stubbed on every path that reaches it. Services call `.hasErrors()` on the result, so a `null` throws.
- Reset mocks in the test class `@BeforeEach` when stubs from one test would leak into the next.

Test class:
- `@BeforeAll`: `server = MockServerFactory.createServer(freePort())`, then `server.start()`. Use a free port from `new ServerSocket(0)`. Never hardcode it.
- `@AfterAll`: `server.stopServer()`.
- Call the server with `java.net.http.HttpClient`. Do not build Spark requests by hand.
- Assert the HTTP status, the `success` flag, and the `data` or `errors` fields. Parse the body with Gson `JsonParser`.
- Cover the CRUD path, cache invalidation (`verify(MockServerFactory.mockRedisCacheRepository).delete(...)`), validation (400), not found (404), `/ping` returning `UP`, and the `Correlation-ID` echo.
- Create data inside each test with a fresh UUID or a fresh create call. Tests must not depend on order.

Rules:
- One Spark server per JVM. Keep all integration tests for one service in one class, or stop Spark between classes.
- Do not assert on log output here. Log fields are covered by unit tests on the filter and MDC classes.
- WireMock is only for external HTTP upstreams (Feign clients). It is not used for the service's own routes.
- Repository tests mock `Jdbi` and `<X>DBInterface`. No real Postgres in any test. See `java-service-scaffold` section 8a.

Sample: `personal_project/java-service-skills-test/src/test/java/com/example/service/integration/` (`MockServerFactory.java`, `ItemApiIntegrationTest.java`).

---

## 4. Checklist

- [ ] New metrics follow the naming table. Tags are low-cardinality.
- [ ] Metrics go through `InstrumentationService`, not raw `StatsDClient`.
- [ ] External calls have latency tracking (annotation or Feign metrics).
- [ ] Tests cover success and each error branch. Coverage stays at or above 95%.
- [ ] Each feature with an HTTP route has an `*ApiIntegrationTest` covering its CRUD path against `MockServerFactory` (mocked repository and cache, no Docker).
