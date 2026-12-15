# Database

`baseline/V1__baseline.sql` is the PostgreSQL 16 schema of the running system: 41 tables, captured by
applying the 21 existing migrations to an empty database and dumping the result (schema only, no data).

It is the Flyway baseline for the new backend and the schema used by its tests.
Until cut-over the first-generation system owns schema changes; re-capture the baseline when it changes.
