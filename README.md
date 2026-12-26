# Java Service Skills Test

A simple Java 21 REST service built on the Spark microserver. It manages items, stores them in PostgreSQL, and uses Redis as a read-through cache.

> This is sample generated code created using the `java-service-bootstrap` skills.
> Skills reference: https://github.com/aarans98/java-skills

## Features

- Create, read, replace, and delete items over HTTP
- PostgreSQL persistence via Jdbi, with Flyway migrations
- Redis read-through cache for item lookups, invalidated on update and delete
- Health check endpoint that reports shutdown state
- Docker Compose setup for the app, Postgres, Redis, and migrations

## Tech Stack

- Java 21
- Gradle
- Spark (microserver, no Spring, no DI framework)
- Jdbi and PostgreSQL
- Flyway
- Redis
- Docker and Docker Compose

## Endpoints

| Method | Path | Purpose |
|---|---|---|
| GET | `/ping` | Health check. Returns `200 UP` while serving, `503 DOWN` during shutdown |
| POST | `/v1/items` | Create an item |
| GET | `/v1/items/:id` | Get an item (Redis cache first, then database) |
| PUT | `/v1/items/:id` | Replace an item and invalidate its cache entry |
| DELETE | `/v1/items/:id` | Delete an item and invalidate its cache entry |

## Project Structure

```
src/main/java/com/example/service/
  Main.java, Server.java, AppConfig.java   Entry point and HTTP server setup
  controller/                              Request handlers
  service/                                 Business logic and validation
  repository/                              Postgres and Redis access
  contracts/                               Request and response types
  factory/                                 ServerFactory is the composition root
  constants/                               Config and error keys
src/main/java/com/example/db/migration/  Flyway migrations
```

## Getting Started

### Prerequisites

- JDK 21
- Docker with Compose (v2 plugin)

### Run with Docker

```bash
cp .env.example .env           # set DB_NAME, DB_USERNAME, DB_PASSWORD
docker compose up --build
```

The app listens on `APP_HOST_PORT` (default `4000`). Migrations run in the `migrate` service before the app starts.

Stop and remove volumes:

```bash
docker compose down -v
```

### Build and Test Locally

```bash
./gradlew build                # compile, test, coverage gate (95%)
./gradlew test                 # tests only
./gradlew installDist          # runnable distribution in build/install/
```

Tests use mocked dependencies (`MockServerFactory`, mocked Jdbi and DB interfaces), so they do not need Docker.

## Configuration

| Key | Required | Default |
|---|---|---|
| `DB_HOST` | yes | - |
| `DB_PORT` | no | `5432` |
| `DB_NAME` | yes | - |
| `DB_USERNAME` | yes | - |
| `DB_PASSWORD` | yes | - |
| `DB_POOL_SIZE` | no | `20` |
| `FLYWAY_MIGRATE_TARGET` | no | latest |
| `REDIS_HOST` | yes | - |
| `REDIS_PORT` | no | `6379` |
| `REDIS_PASSWORD` | no | none |
| `REDIS_TIMEOUT_MS` | no | `500` |
| `REDIS_CACHE_TTL_SECONDS` | no | `300` |
| `APP_PORT` | no | `4000` |
| `LOG_LEVEL` | no | `INFO` |

Secrets such as `DB_PASSWORD` must come from environment variables or a secrets manager. Do not hardcode them.