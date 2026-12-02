# ADR-0003: Messaging — Kafka with transactional outbox

- Status: Proposed
- Date: 2026-12-02

## Context

Services must react to each other's changes (an invoice turns a reservation into a sale; a price
change refreshes caches; a GRN raises stock levels and may clear low-stock alerts). Writing to the
database and publishing to a broker in two steps loses or duplicates events when one side fails.
We need an ordered, replayable event log per aggregate, available on AWS (MSK) and on-prem.

## Decision

1. **Apache Kafka in KRaft mode** is the event backbone: Amazon MSK 4.2.x on AWS, `apache/kafka`
   4.2.x locally, Strimzi on Kubernetes/OpenShift on-prem. No ZooKeeper anywhere.
2. **Transactional outbox via Spring Modulith 2.2** event publication registry (JDBC):
   - Domain code publishes application events inside the business transaction.
   - The registry stores them in `event_publication` in the **same transaction**.
   - Events marked `@Externalized("furnistore.<service>.<aggregate>.v1::#{tenantId + ':' + id}")`
     are sent to Kafka after commit; incomplete publications are retried on restart and by a
     scheduled resubmission job; completed rows are archived/purged.
3. **Envelope**: CloudEvents 1.0 (structured JSON) with extension attributes `tenantid`,
   `traceparent`, `schemaversion`. Payloads are versioned JSON; additive changes only within a
   major version; breaking change = new topic `...v2` with a dual-publish period.
4. **Delivery is at-least-once**. Every consumer is idempotent: it records the CloudEvents `id`
   in `processed_event` (inbox) in the same transaction as its side effects and skips duplicates.
5. **Ordering**: message key `<tenantId>:<aggregateId>` keeps per-aggregate order.
6. **Failures**: consumer retries with backoff, then a dead-letter topic `<topic>.dlt` with an
   alert; a replay tool re-publishes from the DLT.
7. Topics are created by infrastructure code (Terraform / Strimzi `KafkaTopic`), not by apps.
   Defaults: 6 partitions, replication factor 3 (1 locally), retention 7 days, compacted topics for
   snapshot-style events (e.g. tenant settings).
8. **Debezium (CDC from the outbox table)** is kept as a later option if the Modulith publisher
   becomes a throughput bottleneck; the outbox table design does not block that move.

## Consequences

- No lost or phantom events across DB/broker failures.
- Eventual consistency between services; UIs must tolerate a short delay (e.g. stock level after
  an invoice). Projections show "last updated" when it matters.
- Kafka is heavy for a tiny intranet install. Decision (2026-12-02): **Kafka is the only broker**
  in every deployment; small intranet installs run a single KRaft broker (replication factor 1,
  backed up with the database). No RabbitMQ variant.
- Schema registry is not used in Phase 1 (JSON + contract tests with Pact message pacts).

## Alternatives considered

- **RabbitMQ**: lighter on-prem, but no log replay, and supporting two brokers doubles the
  messaging test matrix.
- **Amazon SNS/SQS or EventBridge**: managed, but AWS-only; breaks on-prem portability.
- **Publish directly after commit (no outbox)**: simple, loses events on crashes.
- **Debezium now**: robust, but adds Kafka Connect to every deployment from day one.
