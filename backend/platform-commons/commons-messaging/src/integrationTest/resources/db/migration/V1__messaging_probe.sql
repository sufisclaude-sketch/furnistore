-- Test-only service schema; the platform migrations (audit_log, event_publication) run after it.
create table messaging_probe (
    id uuid primary key
);
