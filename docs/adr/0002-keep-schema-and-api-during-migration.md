# 2. Keep the database schema and the HTTP API during the migration

Date: 2026-12-15 · Status: accepted

## Context
The shop is live with real customers, orders and payments. A rewrite with a new schema would need a data
migration and a single risky switch.

## Decision
The new backend reads and writes the existing tables and serves the existing URLs and JSON shapes.
Modules are switched one at a time at the reverse proxy.

## Consequences
No data migration and an easy rollback. Some table and field names are not what we would choose today;
they are improved after cut-over, one Flyway migration at a time.
