-- catalog-service baseline. Tables arrive in later steps.
-- pgcrypto is the only extension we allow (ADR-0004). It is a trusted extension, so the database
-- owner (catalog_migrator) can create it without superuser rights.
create extension if not exists pgcrypto;
