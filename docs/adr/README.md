# Architecture Decision Records

Format: short MADR-style records. One decision per file, numbered, never deleted. To change a
decision, add a new ADR that supersedes the old one and update the old one's status.

Status values: `Proposed` → `Accepted` → (`Superseded by ADR-xxxx` | `Deprecated`).

| ADR | Title | Status |
|---|---|---|
| [0001](0001-tenancy-model.md) | Tenancy model: shared DB + RLS, dedicated DB option | Proposed |
| [0002](0002-identity-provider.md) | Identity provider: Keycloak behind standard OIDC | Proposed |
| [0003](0003-messaging-and-outbox.md) | Messaging: Kafka with transactional outbox | Proposed |
| [0004](0004-database-per-service.md) | Database per service | Proposed |
| [0005](0005-api-versioning.md) | API versioning | Proposed |
| [0006](0006-money-handling.md) | Money handling | Proposed |
| [0007](0007-country-tax-and-einvoicing-plugins.md) | Country-based tax and e-invoicing plug-ins | Proposed |
| [0008](0008-aws-hosting.md) | AWS hosting with on-prem portability | Proposed (deferred until after local testing) |
| [0009](0009-redis-and-minio.md) | Redis for cache and sessions, MinIO for object storage | Accepted |
| [0010](0010-gradle-build.md) | Gradle (Kotlin DSL) as the backend build tool | Accepted |

## Template

```markdown
# ADR-NNNN: Title

- Status: Proposed
- Date: YYYY-MM-DD
- Deciders: ...

## Context
## Decision
## Consequences
## Alternatives considered
```
