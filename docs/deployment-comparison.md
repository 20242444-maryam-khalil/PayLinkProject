# Deployment Comparison (1-Page Summary)

| Option | Startup | Isolation | Best For |
| --- | --- | --- | --- |
| Docker Compose (Local/Dev) | `docker compose up -d --build` | Full (DB, RabbitMQ, 3 mocks, app) | Reproducible M3 verification |
| Host JVM + External Services | Maven + local Postgres/MQ | Partial | Fast single-class debugging |