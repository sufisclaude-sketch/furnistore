-- Platform table (own history flyway_platform_history) for services that consume events: the inbox
-- (ADR-0003). One row per event a consumer has handled, written in the same transaction as the
-- handler's changes, so a redelivered event (at-least-once delivery) is skipped.

create table processed_event (
    tenant_id    uuid        not null,
    consumer     text        not null,
    event_id     uuid        not null,
    processed_at timestamptz not null default now(),
    primary key (tenant_id, consumer, event_id)
);

alter table processed_event enable row level security;
alter table processed_event force row level security;
create policy processed_event_tenant_isolation on processed_event
    using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);
