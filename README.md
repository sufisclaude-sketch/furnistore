# FurniStore

Multi-tenant SaaS for furniture stores: inventory, purchasing (GRN), billing and admin, with an
intranet (single-tenant) install option. Read [CLAUDE.md](CLAUDE.md) for the rules and
[docs/architecture.md](docs/architecture.md) for the design.

## Prerequisites

- Docker Desktop (Docker Engine 27+, Compose v2), about 4 GB of memory for the stack
- Any JDK 17+ to run Gradle; JDK 25 to compile (Gradle downloads it if missing)
- Windows: PowerShell (`./dev.ps1`). Linux/macOS: `make`.

## Quick start (local development)

```powershell
./dev.ps1 env      # once: creates .env with random local secrets (git-ignored)
./dev.ps1 up       # PostgreSQL 18, Keycloak 26.8, Kafka 4.2, Redis 8.12, MinIO, Grafana stack
./dev.ps1 check    # unit + Testcontainers integration tests + coverage gate
./dev.ps1 run tenant-service      # in separate terminals: one per service you need
./dev.ps1 run api-gateway
```

Linux/macOS: the same with `make env`, `make up`, `make check`, `make run SVC=tenant-service`.

If another PostgreSQL already uses port 5432 on your machine, set `POSTGRES_HOST_PORT` in `.env`
(e.g. `15432`) before `up`; the services read the same variable.

## Local URLs

| What | URL |
|---|---|
| Swagger UI (all services, through the gateway) | http://localhost:8080/swagger-ui.html |
| API gateway | http://localhost:8080 (`/api/v1/...`) |
| Services (direct) | tenant :8081, catalog :8082, inventory :8083, billing :8084 |
| Actuator (management ports, never routed) | gateway :9080, services :9081–9084 |
| Keycloak | http://localhost:8180 (realm `furnistore`; admin console user `admin`, password `KEYCLOAK_ADMIN_PASSWORD` in `.env`) |
| Dev login | user `platform.admin`, password `KC_DEV_PLATFORM_ADMIN_PASSWORD` in `.env`; TOTP set-up on first login |
| Grafana (metrics, traces, logs) | http://localhost:3000 |
| MinIO S3 API | http://localhost:9000 |
| Kafka | localhost:9092 |

## Repository layout

`backend/` (Gradle, Java 25, Spring Boot 4), `web/` (React), `mobile/` (Flutter), `design/`,
`docs/` (architecture, ADRs, ERDs, OpenAPI), `infra/` (Docker Compose now; Helm and Terraform later).
