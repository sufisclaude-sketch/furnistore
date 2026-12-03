-- Same role model as infra/docker-compose/postgres/init (ADR-0001): Flyway runs as the owner,
-- the application connects as a non-owner, non-superuser role, so Row-Level Security applies.
CREATE ROLE svc_migrator LOGIN PASSWORD 'migrator-test-pw';
CREATE ROLE svc_app LOGIN PASSWORD 'app-test-pw' NOBYPASSRLS;
ALTER DATABASE test OWNER TO svc_migrator;
ALTER SCHEMA public OWNER TO svc_migrator;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO svc_app;
ALTER DEFAULT PRIVILEGES FOR ROLE svc_migrator IN SCHEMA public
  GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO svc_app;
ALTER DEFAULT PRIVILEGES FOR ROLE svc_migrator IN SCHEMA public
  GRANT USAGE, SELECT ON SEQUENCES TO svc_app;
