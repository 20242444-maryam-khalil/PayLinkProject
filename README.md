# PayLinkProject# PayLink — Phase 2 REST API & Tier Security

PayLink is a financial wallet and transaction backend built with **Java 21**, **Spring Boot 3.2.4**, and **Maven**. Phase 2 adds administrative endpoints, audit logging, runtime configuration updates, and account-tier daily limit enforcement.

## Tech Stack

- **Language & Runtime:** Java 21
- **Framework:** Spring Boot 3.2.4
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

## Running Tests

Run the full test suite from the project root:

```bash
docker run --rm -v "%CD%:/app" -w /app maven:3.9-eclipse-temurin-21 mvn test
```
