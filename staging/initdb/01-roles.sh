#!/bin/bash
# Runs once, on the first start of an EMPTY data volume (docker-entrypoint-initdb.d).
# To re-run it: "dc-stg down -v" (wipes the staging database) and "dc-stg up -d postgis".
set -euo pipefail

psql -v ON_ERROR_STOP=1 \
     -v dbname="$POSTGRES_DB" \
     -v root_pw="$DB_ROOT_PASSWORD" \
     -v tools_pw="$DB_TOOLS_PASSWORD" \
     -v external_pw="$DB_EXTERNAL_PASSWORD" \
     -v admin_pw="$DB_ADMIN_PASSWORD" \
     --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<'EOSQL'

-- Extensions need superuser: create them here, NOT in the migrations.
CREATE EXTENSION IF NOT EXISTS postgis;
CREATE SCHEMA partman;
CREATE EXTENSION pg_partman SCHEMA partman;

-- One database role per DatabaseUser entry in the code.
-- ADMIN:    DDL and grants, used only by "sala-radio migrate|validate".
-- ROOT:     data read/write, used by the daemon (ingestion, garbage collector).
-- TOOLS:    authenticated internal requests (dashboards, charts, maps). Reads everything,
--           writes only on tables explicitly granted in the migrations.
-- EXTERNAL: unauthenticated public requests. Reads only tables explicitly granted in the migrations.
CREATE ROLE salaradio_admin    LOGIN PASSWORD :'admin_pw';
CREATE ROLE salaradio_root     LOGIN PASSWORD :'root_pw';
CREATE ROLE salaradio_tools    LOGIN PASSWORD :'tools_pw';
CREATE ROLE salaradio_external LOGIN PASSWORD :'external_pw';

REVOKE ALL ON DATABASE :"dbname" FROM PUBLIC;
GRANT CONNECT ON DATABASE :"dbname"
    TO salaradio_admin, salaradio_root, salaradio_tools, salaradio_external;

ALTER SCHEMA public OWNER TO salaradio_admin;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO salaradio_root, salaradio_tools, salaradio_external;

-- Default privileges: tables/partitions/sequences created by the admin role.
-- ROOT can read and write everything.
ALTER DEFAULT PRIVILEGES FOR ROLE salaradio_admin IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO salaradio_root;
ALTER DEFAULT PRIVILEGES FOR ROLE salaradio_admin IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO salaradio_root;
-- TOOLS can read everything by default; writes are granted per table.
ALTER DEFAULT PRIVILEGES FOR ROLE salaradio_admin IN SCHEMA public
    GRANT SELECT ON TABLES TO salaradio_tools;
-- EXTERNAL gets NOTHING by default: a new table is never publicly readable by accident.
-- Expose a table with an explicit "GRANT SELECT ON <table> TO salaradio_external" in a migration.

-- pg_partman: the admin role runs create_partition() in migrations and owns the partition sets.
GRANT ALL ON SCHEMA partman TO salaradio_admin;
GRANT ALL ON ALL TABLES IN SCHEMA partman TO salaradio_admin;
GRANT EXECUTE ON ALL FUNCTIONS IN SCHEMA partman TO salaradio_admin;
GRANT EXECUTE ON ALL PROCEDURES IN SCHEMA partman TO salaradio_admin;
-- Needed by pg_partman for temp tables; the REVOKE ALL ... FROM PUBLIC above removed the default.
GRANT TEMPORARY ON DATABASE :"dbname" TO salaradio_admin;

-- Guard rails per role (they apply at every login, whatever the application does).
-- Tune the timeouts against your slowest legitimate query.
ALTER ROLE salaradio_external CONNECTION LIMIT 20;
ALTER ROLE salaradio_external SET statement_timeout = '5s';
ALTER ROLE salaradio_external SET idle_in_transaction_session_timeout = '10s';
ALTER ROLE salaradio_external SET default_transaction_read_only = on;

ALTER ROLE salaradio_tools CONNECTION LIMIT 20;
ALTER ROLE salaradio_tools SET statement_timeout = '30s';
ALTER ROLE salaradio_tools SET idle_in_transaction_session_timeout = '30s';
EOSQL