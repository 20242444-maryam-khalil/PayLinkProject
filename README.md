# PayLinkProject# PayLink — Phase 2 REST API & Tier Security

PayLink is a financial wallet and transaction backend built with **Java 21**, **Spring Boot 3.2.4**, and **Maven**. Phase 2 adds administrative endpoints, audit logging, runtime configuration updates, and account-tier daily limit enforcement. Milestone 3 adds biller integration adapters/factories, async webhook callbacks, observer-based notifications, daily reconciliation, standalone mock biller containers, Docker Compose orchestration, and operational scripts.

## Quick Start (2 Commands)

cp .env.example .env
docker compose up -d --build

## Tech Stack

- **Language & Runtime:** Java 21 (Spring Boot app), Python 3.12 Alpine (mock billers)
- **Framework:** Spring Boot 3.2.4
- **Messaging & Persistence:** RabbitMQ (3.13 Management Alpine), PostgreSQL (16 Alpine)
- **Build Tool:** Maven (`mvn test`)
- **Testing:** JUnit 5, Mockito, Spring MockMvc

## Account Tier Limits

| Tier         | Daily Limit      | Behavior Above Limit              |
| :----------- | :--------------- | :-------------------------------- |
| **BASIC**    | 5,000 EGP / day  | Throws `IllegalArgumentException` |
| **VERIFIED** | 30,000 EGP / day | Throws `IllegalArgumentException` |

## Key Components (Member 1)

- `AdminController` (`/api/admin`):
  - `GET /api/admin/stats/daily` — Daily statistics summary (`@DateTimeFormat(iso = DateTimeFormat.ISO.DATE)`).
  - `GET /api/admin/audit-logs` — Recent audit log entries (`findTop50ByOrderByCreatedAtDesc()`).
  - `GET /api/admin/config` — Returns current runtime configuration.
  - `PUT /api/admin/config` — Updates runtime configuration and records an `UPDATE_RUNTIME_CONFIG` audit log entry.
- `AccountTierLimitService`: Enforces daily transaction limits (`5,000` for `BASIC`, `30,000` for `VERIFIED`).
- `AdminStatsService` & `AuditLogService`: Supports daily stats, runtime configuration, and audit log recording.

## Phase E & F (Mock Billers, Compose & Scripts)

- `mock-billers/electroco` (8081), `mock-billers/aquaco` (8082), `mock-billers/topupnet` (8083), `db` (5432), `rabbitmq` (5672/15672), `app` (8080)
- `docs/ADR-002.md` and `docs/deployment-comparison.md`
- Scripts: `scripts/healthcheck.sh`, `scripts/rollback.sh`

## Running Tests & Push

docker run --rm -v "%CD%:/app" -w /app maven:3.9-eclipse-temurin-21 mvn test
python -m py_compile mock-billers/electroco/server.py mock-billers/aquaco/server.py mock-billers/topupnet/server.py
git status && git add -A && git commit -m "feat(m3): complete mock billers, compose, scripts, and docs" && git push -u origin feat/m3-complete