---
name: java-service-scaffold
description: Scaffold a new Java 21 Spark microservice - folder layout, build.gradle, standard libraries, Main/ServerFactory/Server bootstrap, and env-driven config. Use when creating or standardizing a Java service project.
---

# Java Service Scaffold

Base pattern: Java 21 + Gradle + Lombok + Spark microserver. No Spring. No DI framework.
All objects are wired by hand in one composition root (`ServerFactory`).

Use `com.example.service` as the base package in examples. Replace it with the real one.

Companion skills:
- `java-service-components` - request path components (controller, service, enricher, fetcher, contracts, transformer, interceptor)
- `java-service-integrations` - outbound adapters (Feign client, Redis repository, Kafka publisher)
- `java-service-support` - JSON, validators, utils, constants, interim models
- `java-service-cross-cutting` - errors, logging, MDC
- `java-service-metrics-and-tests` - metrics, AspectJ tracking, test conventions

---

## 1. Folder structure

```
<project>/
├── build.gradle
├── CLAUDE.md
├── docs/
├── src/
│   ├── main/
│   │   ├── java/com/example/service/
│   │   │   ├── Main.java            # entry point
│   │   │   ├── Server.java          # routes, filters, lifecycle
│   │   │   ├── annotations/         # custom annotations (@TrackExternalCall)
│   │   │   ├── aspects/             # AspectJ aspects (latency, event metrics)
│   │   │   ├── clients/             # outbound HTTP/gRPC clients
│   │   │   │   └── models/          # client-side request/response DTOs
│   │   │   ├── constants/           # AppConstants, ConfigConstants, MetricConstants, ErrorConstants
│   │   │   ├── contracts/           # API DTOs, error record, event payloads
│   │   │   ├── controller/          # HTTP route handlers
│   │   │   ├── db/migration/flyway/ # Flyway runner (separate entry point, not part of server boot)
│   │   │   ├── enrichers/           # pipeline steps (request / response)
│   │   │   ├── exception/           # ServiceException
│   │   │   ├── factory/             # wiring helpers: clients, pools, metrics, json, circuit breaker
│   │   │   ├── fetchers/            # parallel data sources
│   │   │   ├── handlers/            # branching helpers (experiment / strategy logic)
│   │   │   ├── instrumentation/     # metric wrapper over StatsD
│   │   │   ├── interceptors/        # request filters that set user/context
│   │   │   ├── interimmodels/       # internal pipeline state objects
│   │   │   ├── logging/             # MDCPutUtil and shared log helpers
│   │   │   │   └── mdc/             # one MDC class per domain
│   │   │   ├── mappers/             # model <-> proto / DTO conversion
│   │   │   ├── model/               # Result<T>, ValidationResult
│   │   │   ├── publisher/           # Kafka producer wrapper
│   │   │   ├── repository/          # Redis and Postgres access
│   │   │   │   ├── mapper/          # Jdbi RowMapper per domain model
│   │   │   │   └── <X>DBInterface.java  # Jdbi SqlObject SQL interfaces (Postgres)
│   │   │   ├── service/             # business logic
│   │   │   ├── transformers/        # Spark response transformers
│   │   │   ├── utils/               # static helpers (JSON, request context, error builders)
│   │   │   └── validators/          # JSON schema and field validators
│   │   └── resources/
│   │       ├── application.yml      # defaults only, real values come from env
│   │       ├── db/migration/            # Flyway SQL files: V<version>__<desc>.sql
│       ├── logback.xml
│   │       └── schemas/             # JSON schema files
│   └── test/
│       ├── java/com/example/service/   # mirror main packages
│       │   └── testdata/               # shared test builders
│       └── resources/
│           ├── requests/               # sample request payloads
│           └── responses/              # sample response payloads
```

Rules:
- Mirror every main package in test.
- One concern per package. Do not put a Redis call in a controller.
- Put domain sub-packages inside a package when there are many (`clients/<vendor>/`).

---

## 2. Standard libraries

| Concern | Library | Notes |
|---|---|---|
| Web server | `org.zoomba-lang:spark-core` 3.x | Static `spark.Spark.*` routing API |
| JSON | `com.google.code.gson:gson` | One shared `Gson` in `factory/GsonFactory` |
| JSON schema | `com.github.everit-org.json-schema` | Request validation |
| HTTP client | OpenFeign (`feign-core`, `feign-gson`, `feign-httpclient`, `feign-slf4j`) | Declarative interface clients |
| Resilience | `resilience4j-circuitbreaker`, `resilience4j-feign` | Circuit breaker per upstream |
| Redis | `redis.clients:jedis` | Sentinel pool via `JedisSentinelPool` |
| Kafka | `org.apache.kafka:kafka-clients` | Wrap in a thin `KafkaProducer` class |
| DB migrations | `org.flywaydb:flyway-core`, `flyway-database-postgresql`, `org.postgresql:postgresql` | Runner in section 8 |
| Postgres access | `org.jdbi:jdbi3-core`, `jdbi3-sqlobject`, `com.zaxxer:HikariCP` | Pool and `Jdbi` in `DBFactory`, repositories in section 8a |
| gRPC | Generated stubs from your `.proto` | Only use codegen clients |
| Logging | SLF4J + Logback + `logstash-logback-encoder` | JSON logs to stdout |
| Metrics | Micrometer (`prometheus`, `statsd` registries), `java-dogstatsd-client` (`com.timgroup.statsd`) | Dual export |
| Metrics for Feign | `metrics-httpclient`, `metrics-feign` | Client latency and pool metrics |
| AOP | `org.aspectj:aspectjrt`, `aspectjweaver`, freefair post-compile weaving | Annotation-driven metrics |
| Utils | `commons-lang3`, Lombok | `@Builder(toBuilder = true)`, `@Slf4j` |
| Config | Small `AppConfig` class (section 7), no external lib | All values read from env |
| Test | JUnit 5, Mockito, WireMock, `system-stubs-jupiter`, `jsonassert` | Env var stubbing in tests |
| Build | Gradle, shadow plugin, JaCoCo, SonarQube | JaCoCo gate 95% |

Use a private/internal library only through its own factory or client wrapper.

---

## 3. build.gradle skeleton

```groovy
plugins {
    id 'java'
    id 'application'
    id 'jacoco'
    id 'com.github.johnrengelman.shadow' version '8.1.1'
    id 'io.freefair.lombok' version '8.10'
    id 'io.freefair.aspectj.post-compile-weaving' version '8.10'
}

group = 'com.example'

application {
    mainClass = 'com.example.service.Main'
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

ext {
    feignVersion = '13.2.1'
    resilienceVersion = '2.2.0'
}

dependencies {
    implementation 'org.zoomba-lang:spark-core:3.0.2'
    implementation 'com.google.code.gson:gson:2.11.0'
    implementation 'org.apache.commons:commons-lang3:3.19.0'
    implementation "io.github.openfeign:feign-core:${feignVersion}"
    implementation "io.github.openfeign:feign-gson:${feignVersion}"
    implementation "io.github.openfeign:feign-httpclient:${feignVersion}"
    implementation "io.github.resilience4j:resilience4j-circuitbreaker:${resilienceVersion}"
    implementation 'redis.clients:jedis:3.10.0'
    implementation 'org.flywaydb:flyway-core:10.20.1'
    implementation 'org.flywaydb:flyway-database-postgresql:10.20.1'
    implementation 'org.postgresql:postgresql:42.7.4'
    implementation 'org.jdbi:jdbi3-core:3.45.4'
    implementation 'org.jdbi:jdbi3-sqlobject:3.45.4'
    implementation 'com.zaxxer:HikariCP:5.1.0'
    implementation 'ch.qos.logback:logback-classic:1.5.13'
    implementation 'net.logstash.logback:logstash-logback-encoder:7.0.1'
    implementation 'io.micrometer:micrometer-registry-prometheus:1.10.5'
    implementation 'org.aspectj:aspectjrt:1.9.23'
    implementation 'org.aspectj:aspectjweaver:1.9.23'

    testImplementation 'org.junit.jupiter:junit-jupiter:<version>'
    testImplementation 'org.mockito:mockito-junit-jupiter:<version>'
    testImplementation 'com.github.tomakehurst:wiremock-jre8:<version>'
}

test {
    useJUnitPlatform()
}

jacocoTestCoverageVerification {
    violationRules {
        rule {
            limit {
                minimum = 0.95
            }
        }
    }
}
```

Coverage exclusions (keep out of the 95% gate): `factory`, `Main`, `Server`, `contracts`, `constants`, `annotations`.
Replace `<version>` with versions from your BOM or version catalog.

---

## 4. Entry point: Main

`Main` only starts the server and registers shutdown. No logic.

```java
package com.example.service;

import com.example.service.factory.ServerFactory;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class Main {
    public static void main(String[] args) {
        log.info("Starting service.");
        Server server = ServerFactory.createServer();
        server.start();

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("Stopping service...");
            server.stopServer();
        }));
    }
}
```

---

## 5. Composition root: ServerFactory

`ServerFactory` is the only place that calls `new` on services, clients, and controllers.
Other classes receive dependencies through constructors.

Rules:
- Private constructor, all methods `static`.
- Two overloads of `createServer`:
  - `createServer()` reads env and builds real infra (pools, Kafka, Redis).
  - `createServer(...deps)` takes infra as parameters, so tests can inject mocks.
- Build in layers: config → infra → clients → repositories → services → enrichers → validators → controllers → interceptors → `Server`.

```java
package com.example.service.factory;

public class ServerFactory {

    private ServerFactory() {
    }

    public static Server createServer() {
        AppConfig configuration = AppConfig.fromEnv(Set.of("APP_PORT"));
        StatsDClient statsDClient = new NonBlockingStatsDClient(
                configuration.getString("STATSD_METRICS_PREFIX", "app"),
                configuration.getString("STATSD_HOST"),
                configuration.getInt("STATSD_PORT", 8125));

        RedisCacheRepository redisCacheRepository = new RedisCacheRepository(
                new RedisPoolManager(RedisConnectionFactory.buildSentinelPool(configuration)), statsDClient);

        return createServer(configuration, statsDClient, redisCacheRepository);
    }

    public static Server createServer(AppConfig configuration,
                                      StatsDClient statsDClient,
                                      RedisCacheRepository redisCacheRepository) {
        InstrumentationService instrumentationService =
                new InstrumentationService(statsDClient, configuration.getString("APP_NAME", "app"));
        TrackExternalCallAspect.setInstrumentationService(instrumentationService);

        // Clients
        ItemApiClient itemApiClient = new ItemApiClient(
                ItemApiFactory.makeItemApi(new MetricRegistry(), configuration), instrumentationService);

        // Services
        HttpMetricsService httpMetricsService = new HttpMetricsService(instrumentationService, new Gson());
        ItemService itemService = new ItemService(redisCacheRepository, itemApiClient, instrumentationService);

        // Validators
        SchemaValidator schemaValidator = new SchemaValidator(builder().failEarly().build());
        ItemValidator itemValidator = new ItemValidator(schemaValidator);

        // Controllers
        ItemController itemController = new ItemController(itemService, itemValidator);
        HealthCheckController healthCheckController = new HealthCheckController();

        // Interceptors and handlers
        WideEventFilter wideEventFilter = new WideEventFilter();
        RequestContextInterceptor requestContextInterceptor = new RequestContextInterceptor();
        ErrorHandler errorHandler = new ErrorHandler(httpMetricsService);

        return new Server(configuration, healthCheckController, itemController,
                requestContextInterceptor, errorHandler, httpMetricsService,
                wideEventFilter, new JsonResponseTransformer(),
                new HttpResponseTransformer(new ProtobufResponseMapper()), List.of());
    }
}
```

Keep `Server` constructor as a record with all runtime deps. Avoid a hidden global registry.

---

## 6. Server class

`Server` is a `record` that holds every route handler and filter. `start()` owns the route table.

Startup order inside `start()`:
1. Read port from config.
2. Set default response transformer.
3. Register `before` filters (wide event, context, content type).
4. Register routes (health, metrics, business routes).
5. Register `after` / `afterAfter` filters and exception handlers.
6. `awaitInitialization()`, then mark healthy.

```java
package com.example.service;

public record Server(AppConfig configuration,
                     HealthCheckController healthCheckController,
                     ItemController itemController,
                     RequestContextInterceptor requestContextInterceptor,
                     ErrorHandler errorHandler,
                     HttpMetricsService httpMetricsService,
                     WideEventFilter wideEventFilter,
                     JsonResponseTransformer jsonResponseTransformer,
                     HttpResponseTransformer httpResponseTransformer,
                     List<ExecutorService> managedExecutorServices) {

    private static final String CONTENT_TYPE = "application/json;charset=utf-8";

    public void start() {
        port(configuration.getInt("APP_PORT", 4000));
        defaultResponseTransformer(jsonResponseTransformer);

        before(wideEventFilter::before);
        before(requestContextInterceptor::intercept);
        before("/*", (request, response) -> response.type(CONTENT_TYPE));

        get("/ping", httpMetricsService.trace(healthCheckController), jsonResponseTransformer);

        path("/v1/items", () -> {
            post("", httpMetricsService.trace(httpResponseTransformer.transform(itemController::create)));
            get("/:id", httpMetricsService.trace(httpResponseTransformer.transform(itemController::get)));
        });

        after("/*", httpMetricsService::onResponse);
        exception(ServiceException.class, errorHandler::handleServiceException);
        exception(Exception.class, errorHandler::handleGenericException);
        afterAfter(wideEventFilter::after);
        afterAfter((request, response) -> RequestContext.clear());

        awaitInitialization();
        healthCheckController.beginServing();
    }

    public void stopServer() {
        healthCheckController.stopServing();
        try {
            Thread.sleep(configuration.getLong("GRACEFUL_SHUTDOWN_PERIOD_MS", 1000));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            shutdownExecutorServices();
            stop();
        }
    }

    private void shutdownExecutorServices() {
        long timeoutMs = configuration.getLong("EXECUTOR_SHUTDOWN_TIMEOUT_MS", 1500);
        for (ExecutorService executor : managedExecutorServices) {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(timeoutMs, TimeUnit.MILLISECONDS)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }
}
```

Standard endpoints every service exposes:
| Path | Purpose |
|---|---|
| `GET /ping` | Health. 200 while serving, 503 during shutdown. |
| `GET /actuator/prometheus` | Prometheus scrape. Set `Cache-Control: no-store`. |

Shutdown sequence: stop health → wait grace period → drain executors → stop Spark.

---

## 6a. Wide event filter

One structured log line per HTTP request, emitted last. Every field the request touched rides in MDC, so logs written during the request carry it too. Wide event is the per-request summary line and replaces the old `CanonicalRequestLogger`. Do not keep both: two summary lines per request is a bug.

Rules:
- Class lives in `interceptors/WideEventFilter`. Plain SLF4J `MDC`, no per-domain MDC classes.
- `before` registers first, so every later log line has the fields.
- Skip `GET /ping` and `HEAD`. Mark the request as attached only when not skipped, so `after` does nothing for skipped requests.
- Correlation ID: `Correlation-ID` header, then `debug-id`, then a random UUID. Echo it in the `Correlation-ID` response header.
- Emit in `afterAfter`. It runs after exception handlers, so `response.status()` is final.
- Level: `ERROR` for status `>= 500`, `INFO` otherwise. Fields: `correlation_id`, `http_method`, `http_path`, `http_status`, `duration_ms`, `user_agent` (when present).
- `MDC.clear()` in `finally`. Spark reuses worker threads, so a leaked key lands on the next request.
- Never log request or response bodies by default. Bodies carry PII and secrets. Add a flag only with a clear need.
- No `Result`, no throwing. The filter observes, it does not decide the response.
- Error detail: the status code drives the level. Handlers write error fields to `ErrorMDC` before returning (`java-service-cross-cutting` section 1). The filter's `after` picks them up on the same thread.

```java
package com.example.service.interceptors;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.MDC;
import spark.Request;
import spark.Response;

import java.util.UUID;

@Slf4j
public class WideEventFilter {

    private static final String ATTACHED_ATTRIBUTE = "_we.attached";
    private static final String START_TIME_ATTRIBUTE = "_we.start_time";

    private static final String HEADER_CORRELATION_ID = "Correlation-ID";
    private static final String HEADER_DEBUG_ID = "debug-id";
    private static final String HEADER_USER_AGENT = "User-Agent";

    private static final String HEALTH_PATH = "/ping";
    private static final String HTTP_HEAD = "HEAD";

    private static final String MDC_CORRELATION_ID = "correlation_id";
    private static final String MDC_HTTP_METHOD = "http_method";
    private static final String MDC_HTTP_PATH = "http_path";
    private static final String MDC_HTTP_STATUS = "http_status";
    private static final String MDC_DURATION_MS = "duration_ms";
    private static final String MDC_USER_AGENT = "user_agent";

    public void before(Request request, Response response) {
        if (HEALTH_PATH.equals(request.pathInfo()) || HTTP_HEAD.equals(request.requestMethod())) {
            return;
        }

        request.attribute(ATTACHED_ATTRIBUTE, true);
        request.attribute(START_TIME_ATTRIBUTE, System.currentTimeMillis());

        String correlationId = resolveCorrelationId(request);
        response.header(HEADER_CORRELATION_ID, correlationId);

        MDC.put(MDC_CORRELATION_ID, correlationId);
        MDC.put(MDC_HTTP_METHOD, request.requestMethod());
        MDC.put(MDC_HTTP_PATH, request.pathInfo());
        putIfPresent(MDC_USER_AGENT, request.headers(HEADER_USER_AGENT));
    }

    public void after(Request request, Response response) {
        if (!Boolean.TRUE.equals(request.attribute(ATTACHED_ATTRIBUTE))) {
            return;
        }

        try {
            int status = response.status();
            Long startTime = request.attribute(START_TIME_ATTRIBUTE);
            MDC.put(MDC_HTTP_STATUS, String.valueOf(status));
            MDC.put(MDC_DURATION_MS, String.valueOf(System.currentTimeMillis() - startTime));

            if (status >= 500) {
                log.error("request completed");
            } else {
                log.info("request completed");
            }
        } finally {
            MDC.clear();
        }
    }

    private String resolveCorrelationId(Request request) {
        String correlationId = StringUtils.firstNonBlank(
                request.headers(HEADER_CORRELATION_ID),
                request.headers(HEADER_DEBUG_ID));
        return correlationId != null ? correlationId : UUID.randomUUID().toString();
    }

    private static void putIfPresent(String key, String value) {
        if (StringUtils.isNotBlank(value)) {
            MDC.put(key, value);
        }
    }
}
```

Wiring: `ServerFactory` builds `new WideEventFilter()` and passes it into `Server`. `Server.start()` registers `before(wideEventFilter::before)` first and `afterAfter(wideEventFilter::after)` after the exception handlers.

Tests (`src/test/java/.../interceptors/WideEventFilterTest.java`):
- Mock Spark `Request` and `Response`. Use `@MockitoSettings(strictness = Strictness.LENIENT)`. `before` and `after` both call `request.attribute(...)`, and strict stubbing trips on the mismatched overloads.
- Capture output with a logback `ListAppender` attached to `(ch.qos.logback.classic.Logger) LoggerFactory.getLogger(WideEventFilter.class)`. Assert level, message, and MDC map.
- Cover: `/ping` skip, `HEAD` skip, header correlation ID, `debug-id` fallback, UUID fallback, `user_agent` absent, INFO on 2xx, ERROR on 5xx, no-op when not attached, MDC cleared after `after`.

---

## 7. Config

- All runtime values come from env vars through `AppConfig`.
- Read with a default: `config.getInt("KEY", 500)`.
- Required keys go in the set passed to `AppConfig.fromEnv(...)` so startup fails fast.
- Put every key name in `ConfigConstants` as a `public static final String`. Never type raw keys twice.
- Name keys `UPPER_SNAKE`, prefixed by the component: `ITEM_API_BASE_URL`, `ITEM_API_READ_TIMEOUT_MS`.
- Feature flags: boolean env var, default `false`, prefix `ENABLE_`.
- Secrets (passwords, tokens, API keys) come from env or a secret manager. Never hardcode.

`AppConfig` is a thin reader over `System.getenv()`:

```java
public final class AppConfig {

    private final Map<String, String> values;

    private AppConfig(Map<String, String> values) {
        this.values = values;
    }

    public static AppConfig fromEnv(Set<String> requiredKeys) {
        Map<String, String> env = System.getenv();
        List<String> missing = requiredKeys.stream()
                .filter(key -> StringUtils.isBlank(env.get(key)))
                .sorted()
                .toList();
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Missing required env vars: " + missing);
        }
        return new AppConfig(env);
    }

    public String getString(String key) {
        return values.get(key);
    }

    public String getString(String key, String defaultValue) {
        return StringUtils.defaultIfBlank(values.get(key), defaultValue);
    }

    public int getInt(String key, int defaultValue) {
        return Integer.parseInt(getString(key, String.valueOf(defaultValue)));
    }

    public long getLong(String key, long defaultValue) {
        return Long.parseLong(getString(key, String.valueOf(defaultValue)));
    }
}
```

```java
public final class ConfigConstants {
    private ConfigConstants() {
    }

    public static final String ITEM_API_BASE_URL = "ITEM_API_BASE_URL";
    public static final String ITEM_API_READ_TIMEOUT_MS = "ITEM_API_READ_TIMEOUT_MS";
    public static final String ENABLE_ITEM_CACHE = "ENABLE_ITEM_CACHE";
}
```

`application.yml` holds non-secret defaults only. Env overrides it.

---

## 8. Database migrations (Flyway)

Any service that owns a Postgres schema runs Flyway. Migrations run as a separate entry point (`Migration.main`), not at server boot. Run it as a deploy step or init job before the service starts.

Rules:
- SQL files live in `src/main/resources/db/migration/`, named `V<version>__<description>.sql` (Flyway default location).
- Runner lives in `db/migration/flyway/Migration.java`. It has only `main()`. It does not touch `Server`.
- DB keys come from `AppConfig` and go in `ConfigConstants`: `DB_HOST`, `DB_PORT` (default `5432`), `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`, `FLYWAY_MIGRATE_TARGET` (optional).
- `DB_USERNAME` and `DB_PASSWORD` are secrets. Load from env or secret manager. Never hardcode.
- Never edit an applied migration. Add a new `V<version>` file.
- `baselineOnMigrate(true)` lets Flyway adopt an existing schema without failing.

```java
package com.example.service.db.migration.flyway;

import com.example.service.AppConfig;
import com.example.service.constants.ConfigConstants;
import com.example.service.factory.DBFactory;
import org.apache.commons.lang3.StringUtils;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;

import java.util.Set;

public class Migration {

    public static void main(String[] args) {
        AppConfig config = AppConfig.fromEnv(Set.of(
                ConfigConstants.DB_HOST,
                ConfigConstants.DB_NAME,
                ConfigConstants.DB_USERNAME,
                ConfigConstants.DB_PASSWORD));

        migrate(
                DBFactory.jdbcUrl(config),
                config.getString(ConfigConstants.DB_USERNAME),
                config.getString(ConfigConstants.DB_PASSWORD),
                config.getString(ConfigConstants.FLYWAY_MIGRATE_TARGET));
    }

    public static void migrate(String jdbcUrl, String username, String password, String target) {
        var flyway = Flyway.configure()
                .dataSource(jdbcUrl, username, password)
                .baselineOnMigrate(true);
        if (StringUtils.isNotBlank(target)) {
            flyway.target(MigrationVersion.fromVersion(target));
        }
        flyway.load().migrate();
    }
}
```

`migrate(...)` is public static so it can be called directly with a JDBC URL. `main` only reads config and delegates.

Constants to add:

```java
public static final String DB_HOST = "DB_HOST";
public static final String DB_PORT = "DB_PORT";
public static final String DB_NAME = "DB_NAME";
public static final String DB_USERNAME = "DB_USERNAME";
public static final String DB_PASSWORD = "DB_PASSWORD";
public static final String FLYWAY_MIGRATE_TARGET = "FLYWAY_MIGRATE_TARGET";
```

Run locally: `./gradlew installDist`, then `java -cp "build/install/<app>/lib/*" com.example.service.db.migration.flyway.Migration`. The `lib/*` classpath brings in Flyway and the Postgres driver. Containers use the same command (section 8b).

---

## 8a. Postgres repositories (Jdbi)

Pattern from `gopay-next-service`. Each store gets two types: a `<X>DBInterface` (SQL only) and a `<X>Repository` (error handling, outcome mapping, transactions). Jdbi is the only DB access library. No JPA/Hibernate.

Pool and `Jdbi` come from one factory, `factory/DBFactory`:

```java
public final class DBFactory {

    private DBFactory() {
    }

    public static String jdbcUrl(AppConfig config) {
        return "jdbc:postgresql://%s:%s/%s".formatted(
                config.getString(ConfigConstants.DB_HOST),
                config.getString(ConfigConstants.DB_PORT, "5432"),
                config.getString(ConfigConstants.DB_NAME));
    }

    public static HikariDataSource createDataSource(AppConfig config) {
        HikariConfig hikariConfig = new HikariConfig();
        hikariConfig.setJdbcUrl(jdbcUrl(config));
        hikariConfig.setUsername(config.getString(ConfigConstants.DB_USERNAME));
        hikariConfig.setPassword(config.getString(ConfigConstants.DB_PASSWORD));
        hikariConfig.setMaximumPoolSize(config.getInt(ConfigConstants.DB_POOL_SIZE, 20));
        return new HikariDataSource(hikariConfig);
    }

    public static Jdbi createJdbi(DataSource dataSource) {
        Jdbi jdbi = Jdbi.create(dataSource);
        jdbi.installPlugin(new SqlObjectPlugin());
        return jdbi;
    }
}
```

- `jdbcUrl` is shared by the pool and by `Migration`, so both point at the same database.
- `createDataSource` builds one `HikariDataSource`. `ServerFactory.createServer()` creates it and passes it to the `createServer(config, ..., dataSource)` overload.
- `Server` holds the `HikariDataSource` and calls `dataSource.close()` in `stopServer()`, after `stop()`.
- Do not add a SQL logger flag by default. If SQL logging is needed for debugging, add it behind a `LOG_SQL` flag, default `false`, and never enable it in prod.

### SQL interface (`<X>DBInterface`)

Plain Jdbi SqlObject interface. No logic, no try/catch.

```java
public interface MembershipDBInterface {

    @RegisterRowMapper(MembershipMapper.class)
    @SqlQuery("SELECT user_id, membership_number, valid_until, version " +
              "FROM gopay_next_memberships " +
              "WHERE user_id = :userId AND status = 'ACTIVE'")
    Optional<Membership> findActiveMember(@Bind("userId") String userId);

    @SqlUpdate("INSERT INTO gopay_next_memberships (user_id, status, version) VALUES (:userId, 'WAITLISTED', 1)")
    void insertWaitlisted(@Bind("userId") String userId);

    @SqlQuery("SELECT user_id FROM gopay_next_memberships WHERE status = 'WAITLISTED' ORDER BY created_at, user_id LIMIT :limit")
    List<String> findOldestWaitlisted(@Bind("limit") int limit);
}
```

Rules:
- Use `@SqlQuery` for reads, `@SqlUpdate` for writes that return a count or nothing.
- Writes that need the new row use `INSERT ... RETURNING` or `UPDATE ... RETURNING` with `@SqlQuery`, and map the result with `@RegisterRowMapper`.
- Bind every value with `@Bind("name")`. Use `@BindList("name")` for `IN (<name>)`. Never concatenate values into SQL.
- Return `Optional<T>` for single-row reads, `List<T>` for many, `int` for update counts (`1` = applied, `0` = guard failed).
- State guards go in the SQL `WHERE` clause (`AND status = 'WAITLISTED'`, `AND referral_code IS NULL`). Do not read then write.
- Use `now()` in SQL for timestamps. Use `nextval('<seq>')` for sequence-backed numbers.
- Keep SQL as string concatenation of short literal lines, one clause per line.

### Row mapper (`repository/mapper/<X>Mapper`)

One `RowMapper<T>` per domain model. Read columns by name. Convert nullable `Timestamp` to `Instant` explicitly.

```java
public class MembershipMapper implements RowMapper<Membership> {

    @Override
    public Membership map(ResultSet rs, StatementContext ctx) throws SQLException {
        Timestamp acked = rs.getTimestamp("welcome_bonus_acknowledged_at");
        return new Membership(
                rs.getString("user_id"),
                rs.getLong("membership_number"),
                rs.getTimestamp("valid_until").toInstant(),
                rs.getLong("version"),
                acked == null ? null : acked.toInstant());
    }
}
```

Use `@RegisterRowMapper` on each DBInterface method, not a global `registerRowMapper` call in the constructor. Global registration hides which query uses which mapper.

### Repository (`<X>Repository`)

Constructor takes `Jdbi`. Every public method follows the same shape:

```java
public Optional<Membership> findActiveMember(String userId) {
    try {
        return dbi.onDemand(MembershipDBInterface.class).findActiveMember(userId);
    } catch (Exception e) {
        RepositoryMdc.logError(userId, "findActiveMember", e);
        throw e;
    }
}
```

Rules:
- Get the DAO with `dbi.onDemand(<X>DBInterface.class)` for single statements. It opens and closes a connection per call.
- On failure: call `RepositoryMdc.logError(identifier, "<methodName>", e)`, then rethrow. `RepositoryMdc` logs the error, sets MDC fields, and increments the `db_call.failure` metric tagged by method. Do not log directly and do not skip the metric.
- Fail-closed reads (for example a whitelist check) catch, call `logError`, and return the safe default (`false`, `Optional.empty()`). Say so in a Javadoc line.
- Validate or normalize input before the query (`ReferralCodeNormalizer.normalize(...)`). Return early for empty input without touching the DB.
- Batch calls with an empty list return `List.of()` without a query.
### Concurrency: unique violation as the guard

Use the primary key or a unique index as the concurrency guard. Do not do check-then-insert.

```java
private static boolean isUniqueViolation(Throwable throwable) {
    for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
        if (cause instanceof SQLException sqlException && "23505".equals(sqlException.getSQLState())) {
            return true;
        }
    }
    return false;
}
```

- Catch the exception, check `isUniqueViolation`, and return an outcome instead of throwing. Walk the cause chain, because Jdbi wraps `SQLException`.
- Model outcomes as a nested enum (`InsertOutcome { INSERTED, ALREADY_EXISTS, FAILED }`). Return a record `MembershipInsertResult(InsertOutcome outcome, Membership membership)` when the caller needs the row.
- Unexpected errors return `FAILED` after `logError`. Unique violations are not logged as errors.
- Conditional state changes return `ALREADY_EXISTS` when the update touched zero rows (`Optional.empty()` from `RETURNING`).

### Transactions

Use `dbi.inTransaction(handle -> ...)` only when one business action writes more than one table. Attach each DAO to the handle:

```java
Membership membership = dbi.inTransaction(handle -> {
    Membership inserted = handle.attach(MembershipDBInterface.class)
            .insertActiveFromReferral(userId, referrerUserId);
    handle.attach(ReferralConversionDBInterface.class)
            .insertPending(referrerUserId, userId, channel);
    return inserted;
});
```

- Single-statement writes stay on `onDemand`. Do not wrap them in a transaction.
- The transaction body throws on failure, which rolls back. The caller catches at the repository level.

### Advisory locks

For cross-instance mutual exclusion (scheduler jobs), use `pg_try_advisory_lock` on a long key. Hold the `Handle` for the lock's lifetime and close it in `finally` or on failure:

```java
Handle handle = dbi.open();
boolean acquired = handle.createQuery("SELECT pg_try_advisory_lock(:key)")
        .bind("key", key).mapTo(Boolean.class).one();
if (!acquired) { handle.close(); return null; }
```

Return `null` or `Optional.empty()` when the lock is busy. Do not block.

### Checklist for a new store

1. `<X>DBInterface` with one method per SQL statement.
2. `mapper/<X>Mapper` for each returned model.
3. `<X>Repository(Jdbi dbi)` with `@RequiredArgsConstructor`. Wrap every method with `logError` + rethrow, or a documented fail-closed default.
4. Add the table's `V<n>__*.sql` migration (section 8).
5. Add `DB_*` keys to `ConfigConstants`. No hardcoded credentials.
6. Tests: repository tests use Mockito mocks for `Jdbi` and `<X>DBInterface` (no Docker, no Testcontainers, no real database). Integration tests use `MockServerFactory` with mocked `<X>Repository` and cache, no Docker.

---

## 8b. Containers (Docker and Compose)

Every service ships a `Dockerfile`, `docker-compose.yml`, `.dockerignore`, and `.env.example`. Compose runs the full stack locally: Postgres, Redis, a one-shot migration, and the app.

### Dockerfile

Multi-stage. Build with the JDK, run with the JRE, run as a non-root user.

```dockerfile
# syntax=docker/dockerfile:1

FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
COPY src src
RUN chmod +x gradlew && ./gradlew --no-daemon installDist -x test

FROM eclipse-temurin:21-jre
RUN groupadd --system app && useradd --system --gid app app
WORKDIR /app
COPY --from=build /workspace/build/install/<app>/ ./
USER app
EXPOSE 4000
ENTRYPOINT ["bin/<app>"]
```

- `installDist` produces `bin/<app>` (start script) and `lib/` (all jars). Use it instead of a shadow jar, so the migration entry point can run from the same image.
- Tests run in the normal build, not in the image build. Pass `-x test` here.
- No secrets in the image. Config comes from env at runtime.

### docker-compose.yml

```yaml
services:
  postgres:
    image: postgres:16-alpine
    environment:
      POSTGRES_DB: ${DB_NAME:?set DB_NAME in .env}
      POSTGRES_USER: ${DB_USERNAME:?set DB_USERNAME in .env}
      POSTGRES_PASSWORD: ${DB_PASSWORD:?set DB_PASSWORD in .env}
    volumes:
      - postgres-data:/var/lib/postgresql/data
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U \"$$POSTGRES_USER\" -d \"$$POSTGRES_DB\""]
      interval: 5s
      timeout: 3s
      retries: 10

  redis:
    image: redis:7-alpine
    healthcheck:
      test: ["CMD", "redis-cli", "ping"]
      interval: 5s
      timeout: 3s
      retries: 10

  migrate:
    build: .
    image: <app>:local
    command: ["java", "-cp", "lib/*", "com.example.service.db.migration.flyway.Migration"]
    environment:
      DB_HOST: postgres
      DB_PORT: "5432"
      DB_NAME: ${DB_NAME:?set DB_NAME in .env}
      DB_USERNAME: ${DB_USERNAME:?set DB_USERNAME in .env}
      DB_PASSWORD: ${DB_PASSWORD:?set DB_PASSWORD in .env}
    depends_on:
      postgres:
        condition: service_healthy
    restart: "no"

  app:
    build: .
    image: <app>:local
    environment:
      APP_PORT: "4000"
      DB_HOST: postgres
      DB_PORT: "5432"
      DB_NAME: ${DB_NAME:?set DB_NAME in .env}
      DB_USERNAME: ${DB_USERNAME:?set DB_USERNAME in .env}
      DB_PASSWORD: ${DB_PASSWORD:?set DB_PASSWORD in .env}
      REDIS_HOST: redis
      REDIS_PORT: "6379"
    ports:
      - "${APP_HOST_PORT:-4000}:4000"
    depends_on:
      migrate:
        condition: service_completed_successfully
      redis:
        condition: service_healthy
    restart: unless-stopped

volumes:
  postgres-data:
```

- `migrate` is a one-shot job. `app` waits for it with `service_completed_successfully`, so the schema is ready before the server boots.
- Both `migrate` and `app` build the same image and share the tag. Only one build is needed, but compose builds each service that has `build:`.
- Required secrets use `${VAR:?message}`, so compose fails fast when `.env` is missing a value.
- Add service-specific dependencies (Kafka, other upstreams) as more services with healthchecks. Do not point the app at them until they are healthy.

### .dockerignore

```
.git
.gradle
.idea
.claude
build
*.md
.env
.env.*
!.env.example
```

### .env.example

```
# Copy to .env and replace every CHANGE_ME value. Never commit .env.
DB_NAME=CHANGE_ME
DB_USERNAME=CHANGE_ME
DB_PASSWORD=CHANGE_ME
# Host port that maps to the app container port 4000
APP_HOST_PORT=4000
```

### Rules

- `.env` is gitignored. Commit only `.env.example`.
- Run containers as a non-root user. Use the JRE image for runtime.
- Migrations run as a separate one-shot container before the app. Never run `Migration` from `Server` boot.
- Validate compose files with `docker compose config -q` (or `docker-compose -f docker-compose.yml config -q` for the v1 standalone binary).

---

## 9. Thread pools

Build pools in small private factory methods. Use env for sizes. Register each pool in the `Server` managed list so it shuts down cleanly.

```java
private static ExecutorService buildFetchExecutor(AppConfig configuration) {
    return new ThreadPoolExecutor(
            configuration.getInt("FETCH_EXECUTOR_CORE_THREADS", 4),
            configuration.getInt("FETCH_EXECUTOR_MAX_POOL_SIZE", 10),
            configuration.getInt("FETCH_EXECUTOR_KEEP_ALIVE_SECONDS", 60),
            TimeUnit.SECONDS,
            new LinkedBlockingQueue<>());
}
```

Bounded queue is better for production. Use `new LinkedBlockingQueue<>(capacity)` when the load can spike.

---

## 10. Naming and code rules

| Item | Rule | Example |
|---|---|---|
| Controller | `<Domain>Controller` | `ItemController` |
| Service | `<Domain>Service` | `ItemService` |
| Client | `<Vendor>Client` or `<Domain>ApiClient` | `ItemApiClient` |
| Factory | `<Thing>Factory` with static methods | `ItemApiFactory.makeItemApi()` |
| Repository | `<Store>Repository` | `RedisCacheRepository` |
| Validator | `<Domain>Validator` | `ItemValidator` |
| Enricher | `<Purpose>Enricher` | `LitmusEnricher` |
| Fetcher | `<Source>Fetcher` | `ItemFetcher` |
| Config key | `UPPER_SNAKE` in `ConfigConstants` | `ITEM_API_BASE_URL` |
| Package | lowercase, no underscores | `interimmodels` |

General rules:
- Lombok `@Slf4j` for logger. Use `private static final Logger` only when a class needs it in a static context.
- DTOs: `@Data @Builder(toBuilder = true)`.
- Constructor injection with `@RequiredArgsConstructor` or `@AllArgsConstructor`.
- Utilities: `final` class, private constructor, static methods.
- No comments in any Java class. Do not add `//`, `/* */`, or Javadoc comments. Express intent through names and small methods.

---

## 11. New service checklist

1. Create folders from section 1 (empty packages are fine).
2. Write `build.gradle` from section 3. Confirm `./gradlew build` passes.
3. Add `ConfigConstants`, `AppConstants`, `MetricConstants`, `ErrorConstants`.
4. Write `Main`, `ServerFactory` (two overloads), `Server` record.
5. Add `HealthCheckController` and `/ping`. Confirm the app starts and returns 200.
5a. If the service uses Postgres: add `db/migration/flyway/Migration` and the first `V1__init.sql` (section 8), then `DBFactory` and the first `<X>DBInterface` + `<X>Repository` (section 8a).
6. Add first domain: contract DTO → validator → service → controller → route.
7. Add `logback.xml` (JSON encoder, section 6a for `WideEventFilter` and the per-request line).
8. Add `ServiceException`, `ErrorHandler`, and exception mapping.
9. Add metrics: `InstrumentationService`, Prometheus endpoint.
10. Add tests mirroring each main package. Hit 95% coverage.
11. Add container files (section 8b): `Dockerfile`, `docker-compose.yml`, `.dockerignore`, `.env.example`. Add `.env` to `.gitignore`. Validate compose config.
12. Write `CLAUDE.md` with build commands, architecture, env keys, Docker commands, and the Agent Rules section (section 12a). Do not add `AGENTS.md` unless asked.

---

## 12a. Agent Rules section (required in every service `CLAUDE.md`)

Append this exact section to the service `CLAUDE.md`. Do not rephrase or drop rules.

```markdown
## Agent Rules (Strict)

1. **Zero guessing.** Do not invent new patterns, libraries, or conventions. Only use what is defined in the skills under `.claude/skills/` or already present in this repo. If no precedent exists, stop and ask.
2. **No architectural refactoring and no renaming** of classes, methods, or variables unless explicitly requested.
3. **Ask when uncertain.** If required context is missing or ambiguous, ask before writing code. State what is unclear and the options considered.
4. **Every change is tested and verified.** Add or update tests for each change, run `./gradlew test` (and the affected test class), and report the actual result. Do not claim success without running the tests.
5. **Lean, modular functions.** Keep functions short and direct. If logic has a long list of steps or branches, split it into several well-named private functions.
```
