# CLAUDE.md

Guidance for Claude Code in this repository.

## Build & Test

```bash
./gradlew build                # compile, test, coverage gate (95%)
./gradlew test                 # tests only
./gradlew test --tests com.example.service.service.ItemServiceTest
./gradlew jacocoTestReport
./gradlew installDist          # runnable dist in build/install/
```

Integration tests use `MockServerFactory` (mocked repository and cache) and repository tests mock `Jdbi` and `<X>DBInterface`. Neither needs Docker.

```bash
./gradlew test --tests 'com.example.service.integration.*'   # HTTP integration tests (mock server)
./gradlew test --tests 'com.example.service.repository.*'    # repository tests (mocked Jdbi)
```

## Docker

```bash
cp .env.example .env           # set DB_NAME, DB_USERNAME, DB_PASSWORD
docker compose up --build      # postgres, redis, migrate (one-shot), app on APP_HOST_PORT (default 4000)
docker compose down -v         # stop and remove volumes
docker compose config -q       # validate compose file
```

`docker compose` is the v2 plugin. If only the v1 standalone binary is installed, use `docker-compose` instead.

Migrations run in the `migrate` service before `app` starts. Do not run them from the server boot.

## Architecture

Java 21 Gradle service on Spark microserver. No Spring, no DI framework. `ServerFactory` is the only composition root.

Request flow: `Server` route -> `ResultRoute` -> `ItemController` -> `ItemValidator` / `ItemService` -> `ItemRepository` (Postgres via Jdbi) + `RedisCacheRepository` (read-through cache).

Endpoints:

| Method | Path | Purpose |
|---|---|---|
| GET | `/ping` | Health, 200 `UP` while serving, 503 `DOWN` during shutdown |
| POST | `/v1/items` | Create item |
| GET | `/v1/items/:id` | Get item, Redis cache first, then store |
| PUT | `/v1/items/:id` | Replace item, invalidates cache |
| DELETE | `/v1/items/:id` | Delete item, invalidates cache |

## Env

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

## Conventions

- Services and repositories return `Result<T>`. Only the Spark boundary converts to HTTP status.
- Config keys live in `ConfigConstants`. No hardcoded hosts, ports, or secrets.
- Skill guides for this layout live in `.claude/skills/`.

## Agent Rules (Strict)

1. **Zero guessing.** Do not invent new patterns, libraries, or conventions. Only use what is defined in the skills under `.claude/skills/` or already present in this repo. If no precedent exists, stop and ask.
2. **No architectural refactoring and no renaming** of classes, methods, or variables unless explicitly requested.
3. **Ask when uncertain.** If required context is missing or ambiguous, ask before writing code. State what is unclear and the options considered.
4. **Every change is tested and verified.** Add or update tests for each change, run `./gradlew test` (and the affected test class), and report the actual result. Do not claim success without running the tests.
5. **Lean, modular functions.** Keep functions short and direct. If logic has a long list of steps or branches, split it into several well-named private functions.
6. **No comments in Java classes.** Do not add `//`, `/* */`, or Javadoc comments to any Java class. Express intent through names and small methods.
