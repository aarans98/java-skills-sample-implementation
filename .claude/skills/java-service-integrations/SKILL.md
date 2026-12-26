---
name: java-service-integrations
description: How to build outbound adapters in this Java Spark service - Feign client with metrics, client wrapper that maps errors to Result, Redis repository, Kafka producer and async publishing. Use when adding or reviewing an external HTTP call, cache store, or event publisher.
---

# Java Service Integrations

Adapters that talk to the outside world: HTTP APIs, Redis, Kafka.
Each adapter returns `Result<T>` and never leaks a raw exception.
Base package in examples: `com.example.service`.

Read `java-service-components` for the `Result<T>` type and service rules.
Read `java-service-support` for JSON setup and shared utils.
For error codes, MDC, and metric naming, read `java-service-cross-cutting`.

---

## 1. Outbound HTTP client (Feign)

Two parts: a declarative interface, and a wrapper class that maps errors and records metrics.

### 1a. Declarative interface

```java
@Timed
@Metered
@ExceptionMetered
@ResponseMetered
public interface ItemApi {

    @Headers({"Content-Type: application/json", "Accept: application/json",
              "Authorization: {authorization}", "debug-id: {correlationId}"})
    @RequestLine("POST /v1/items/search")
    ItemSearchResponse search(@Param("correlationId") String correlationId,
                              @Param("authorization") String authorization,
                              ItemSearchRequest request);
}
```

### 1b. Factory (builds the Feign client)

One static factory per external API. Everything comes from config.

```java
public class ItemApiFactory {

    private ItemApiFactory() {
    }

    public static ItemApi makeItemApi(MetricRegistry registry, AppConfig config) {
        return FeignWithMetrics.builder(registry)
                .retryer(Retryer.NEVER_RETRY)
                .encoder(new GsonEncoder(GsonFactory.getGsonForCamelCaseField()))
                .decoder(new GsonDecoder(GsonFactory.getGson()))
                .logger(new Slf4jLogger(ItemApiFactory.class))
                .logLevel(Logger.Level.valueOf(config.getString("FEIGN_LOG_LEVEL", "HEADERS")))
                .client(buildHttpClient(registry, config))
                .options(new Request.Options(
                        config.getInt("ITEM_API_CONN_TIMEOUT_MS", 500), TimeUnit.MILLISECONDS,
                        config.getInt("ITEM_API_READ_TIMEOUT_MS", 500), TimeUnit.MILLISECONDS,
                        true))
                .target(ItemApi.class, config.getString("ITEM_API_BASE_URL"));
    }

    private static Client buildHttpClient(MetricRegistry registry, AppConfig config) {
        InstrumentedHttpClientConnectionManager manager = InstrumentedHttpClientConnectionManager
                .builder(registry)
                .name(ItemApi.class.getCanonicalName())
                .build();
        manager.setMaxTotal(config.getInt("ITEM_API_MAX_CONN_POOL_SIZE", 30));
        manager.setDefaultMaxPerRoute(config.getInt("ITEM_API_MAX_CONN_POOL_SIZE_PER_ROUTE", 5));

        CloseableHttpClient httpClient = InstrumentedHttpClients.custom(registry)
                .setConnectionManager(manager)
                .build();
        return new ApacheHttpClient(httpClient);
    }
}
```

Rules:
- `Retryer.NEVER_RETRY` by default. Add retries only where the call is idempotent.
- Timeouts and pool sizes always come from config.
- Use `ApacheHttpClient` as the transport.

### 1c. Client wrapper

```java
@AllArgsConstructor
public class ItemApiClient {

    private static final String EXTERNAL_SERVICE = "item_api";
    private static final String SEARCH = "search";

    private final ItemApi itemApi;
    private final InstrumentationService instrumentationService;

    @TrackExternalCall(serviceName = EXTERNAL_SERVICE, methodName = SEARCH)
    public Result<ItemSearchResponse> search(ItemSearchRequest request) {
        try {
            ItemSearchResponse response = itemApi.search(RequestContext.getDebugId(), "Bearer <token-from-config>", request);
            instrumentationService.incrementExternalSuccessCounter(ITEM_API_SUCCESS, SEARCH);
            return Result.success(response);
        } catch (FeignException e) {
            List<Error> errors = ClientUtil.mapFeignExceptionToErrors(e);
            instrumentationService.incrementExternalFailureCounter(ITEM_API_FAILED, SEARCH, errors.getFirst().code());
            UpstreamMdc.logUpstreamError(errors.getFirst(), EXTERNAL_SERVICE);
            return Result.error(errors);
        } catch (Exception e) {
            instrumentationService.incrementExternalFailureCounter(ITEM_API_FAILED, SEARCH, GENERIC_SERVER_ERROR_CODE);
            UpstreamMdc.logUpstreamException(Arrays.toString(e.getStackTrace()), "", EXTERNAL_SERVICE);
            return Result.withError(new Error(GENERIC_SERVER_ERROR_CODE, GENERIC_SERVER_ERROR, e.getMessage()));
        }
    }
}
```

The `Bearer <token-from-config>` placeholder must come from env at runtime. Read it with `configuration.getString(...)`, never a literal.

Client rules:
- Catch `FeignException` first, generic `Exception` second.
- Map every failure to `Result.error(...)` or `Result.withError(...)`.
- Tag metrics with the method name and error code.
- Log upstream error details into MDC (see cross-cutting skill).


---

## 2. Repository (Redis)

Repositories hide the store. Wrap every call in `Result`. Never let a Redis exception escape.

```java
@Slf4j
@RequiredArgsConstructor
public class RedisCacheRepository {

    private final RedisPoolManager redisPoolManager;
    private final StatsDClient statsDClient;

    public Result<String> get(String key, String... tags) {
        try {
            return redisPoolManager.withRedis(jedis -> Result.success(jedis.get(key)));
        } catch (Exception e) {
            log.error("Redis get failed for key: {}", key, e);
            statsDClient.increment(REDIS_EXCEPTION_COUNTER, tags);
            return Result.withError(new Error(GENERIC_SERVER_ERROR_CODE, GENERIC_SERVER_ERROR, "getValueFromRedis"));
        }
    }

    public Result<Void> set(String key, String value, String... tags) {
        try {
            return redisPoolManager.withRedis(jedis -> {
                String reply = jedis.set(key, value);
                return "OK".equals(reply) ? Result.success() : Result.error(List.of(redisError("setValueFromRedis")));
            });
        } catch (Exception e) {
            log.error("Redis set failed for key: {}", key, e);
            statsDClient.increment(REDIS_EXCEPTION_COUNTER, tags);
            return Result.withError(redisError("setValueToRedis"));
        }
    }
}
```

Rules:
- Methods take `String... tags` so metrics can split by call site.
- Log the key, never the full value (values can hold user data).
- One repository per store. Do not share a pool object across unrelated stores.

Pool creation lives in a factory (`RedisConnectionFactory`), not in the repository.

---

## 3. Kafka publisher

Two layers:
1. `KafkaProducer` — one topic, sends bytes, records success/failure metrics.
2. `KafkaPublishingService` — runs `publishAsync` on an executor, looks up the producer by topic.

```java
@Slf4j
@RequiredArgsConstructor
public class KafkaProducer {

    private final String topic;
    private final Producer<String, byte[]> producer;
    private final StatsDClient statsDClient;

    public void publishAsync(AbstractMessage event, String... tags) {
        try {
            producer.send(new ProducerRecord<>(topic, event.toByteArray()));
            statsDClient.increment(KAFKA_SUCCESS, tags);
        } catch (Exception e) {
            log.error("Kafka publish failed for topic {}", topic, e);
            statsDClient.increment(KAFKA_FAILURE, tags);
        }
    }
}
```

```java
@RequiredArgsConstructor
public class KafkaPublishingService {

    @Getter
    private final ExecutorService executorService;
    private final Map<String, KafkaProducer> producers;

    public void publishAsync(KafkaPublishable event) {
        executorService.submit(() -> publish(event));
    }

    private void publish(KafkaPublishable event) {
        KafkaProducer producer = producers.get(event.getTopic());
        if (producer == null) {
            log.error("No producer for topic {}", event.getTopic());
            return;
        }
        producer.publishAsync(event.toProtoMessage());
    }
}
```

Rules:
- Publish events are fire-and-forget. A failed publish never fails the request.
- Payloads are protobuf. Convert the model with `toProtoMessage()`.
- Producers are built in a factory (`KafkaProducerFactory`). Services never build them.
- Gate publishing behind a feature flag (`ENABLE_..._PUBLISHING`).

