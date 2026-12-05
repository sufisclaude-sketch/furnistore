-- Platform table (own history flyway_platform_history) for services that publish events.
-- Spring Modulith 2.2 event publication registry, schema v2 for PostgreSQL, created here instead of
-- by Modulith so the migrator role owns it and the app role only reads and writes it (ADR-0001).
-- It is the transactional outbox (ADR-0003): rows are written in the business transaction and
-- deleted once Kafka has acknowledged the event (spring.modulith.events.completion-mode=delete).
-- No tenant_id: rows carry serialized events of many tenants and are read only by the publisher
-- itself, never through an API.

create table event_publication (
    id                     uuid        not null primary key,
    listener_id            text        not null,
    event_type             text        not null,
    serialized_event       text        not null,
    publication_date       timestamptz not null,
    completion_date        timestamptz,
    status                 text,
    completion_attempts    int,
    last_resubmission_date timestamptz
);

create index event_publication_serialized_event_hash_idx on event_publication using hash (serialized_event);
create index event_publication_by_completion_date_idx on event_publication (completion_date);
