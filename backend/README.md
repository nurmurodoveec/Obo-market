# Backend

Java 21 · Spring Boot 3 · Maven · PostgreSQL 16 · Flyway · JUnit 5

**Status: not started.** The build environment used to prepare this repository could not reach Maven
Central, so no Java code has been compiled or tested yet. Nothing unverified is committed here.

The structure, rules and module order are fixed in
[../docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md) and
[../docs/MIGRATION_PLAN.md](../docs/MIGRATION_PLAN.md). The first module is `catalog`; its contract is
[../api/openapi/catalog.yaml](../api/openapi/catalog.yaml) and its tables are `categories`, `products`,
`product_prices` and `product_images` in [../database/baseline/V1__baseline.sql](../database/baseline/V1__baseline.sql).
