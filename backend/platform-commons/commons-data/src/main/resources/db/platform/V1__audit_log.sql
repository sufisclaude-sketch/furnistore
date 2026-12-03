-- Platform table present in every service database (own Flyway history: flyway_platform_history).
-- Append-only audit trail: who did what, when, with before/after state (CLAUDE.md security rule 8).

create table audit_log (
    id            uuid        primary key default uuidv7(),
    tenant_id     uuid        not null,
    occurred_at   timestamptz not null default now(),
    actor_user_id uuid,
    actor_type    text        not null check (actor_type in ('USER', 'SYSTEM')),
    action        text        not null,
    entity_type   text,
    entity_id     text,
    branch_id     uuid,
    before_state  jsonb,
    after_state   jsonb,
    details       jsonb,
    trace_id      text
);

create index audit_log_tenant_time_idx on audit_log (tenant_id, occurred_at desc);
create index audit_log_tenant_entity_idx on audit_log (tenant_id, entity_type, entity_id);

-- Row-Level Security: every row belongs to exactly one tenant; no tenant set = no rows.
alter table audit_log enable row level security;
alter table audit_log force row level security;
create policy audit_log_tenant_isolation on audit_log
    using (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
    with check (tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid);

-- Append-only, whatever the role's grants: corrections are new rows, never edits.
create function audit_log_reject_mutation() returns trigger
    language plpgsql as
$$
begin
    raise exception 'audit_log is append-only' using errcode = 'insufficient_privilege';
end
$$;

create trigger audit_log_no_update_delete
    before update or delete on audit_log
    for each row execute function audit_log_reject_mutation();

create trigger audit_log_no_truncate
    before truncate on audit_log
    for each statement execute function audit_log_reject_mutation();
