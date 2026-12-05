#!/usr/bin/env bash
# Runs once, when the docker compose PostgreSQL volume is first created (DS-02): the app connects as its own role,
# separate from the schema owner that runs the Flyway migrations, so migrations can limit what the app may do.
# Names and passwords come from the environment (.env); none is written here.
set -euo pipefail
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
  -v app_user="$ENROLLCHECK_APP_USER" -v app_password="$ENROLLCHECK_APP_PASSWORD" <<'SQL'
CREATE ROLE :"app_user" LOGIN PASSWORD :'app_password';
GRANT USAGE ON SCHEMA public TO :"app_user";
SQL
