# Backend

Java 21 · Spring Boot 4 · Maven · PostgreSQL 16 · Spring Data JPA · Flyway · JUnit

One Spring Boot application, split into business modules. The structure and its rules are in
[../docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md); the order in which modules replace the running
system is in [../docs/MIGRATION_PLAN.md](../docs/MIGRATION_PLAN.md).

**Status:** the public catalog module is implemented (4 endpoints). Nothing is deployed.

## Run

The quickest way is the whole stack from the repository root: `docker compose up --build`
(database, backend with a sample catalog, frontend on http://localhost:8081).

To run the backend from source against that database:

```bash
docker compose up -d db
cd backend
OBO_DB_PASSWORD=obo ./mvnw spring-boot:run -Dspring-boot.run.profiles=local
curl http://localhost:8080/api/categories
```

The `local` profile lets Flyway create the schema and loads a small invented catalog
(`src/main/resources/db/local`). Without it the application expects an existing schema and changes
nothing in it.

| Variable | Default | Meaning |
|---|---|---|
| `OBO_DB_URL` | `jdbc:postgresql://localhost:5432/obo` | JDBC URL |
| `OBO_DB_USER` | `obo` | Database user |
| `OBO_DB_PASSWORD` | empty | Database password |
| `PORT` | `8080` | HTTP port |

Health for containers and load balancers: `GET /actuator/health`.

## Test

```bash
./mvnw test      # unit and architecture tests; no database needed
./mvnw verify    # everything below; needs PostgreSQL
```

`verify` compiles with warnings as errors, checks formatting, and runs:

| Tests | What they prove |
|---|---|
| `*Test` in `domain`, `common` | Business rules: money, packaging, pricing, names |
| `CatalogParamsTest` | Every accepted and rejected form of a request parameter |
| `ArchitectureTest` | The layer and module rules of ARCHITECTURE.md |
| `CatalogApiIT` | The API end to end against PostgreSQL |
| `CatalogContractIT` | Real responses match [../api/openapi/catalog.yaml](../api/openapi/catalog.yaml) |

Integration tests (`*IT`) use the database `obo_test` on `localhost:5432` (user and password `obo`),
which `docker compose up -d db` provides. They build the schema with Flyway and roll back every row
they write. Point them elsewhere with `OBO_TEST_DB_URL`, `OBO_TEST_DB_USER`, `OBO_TEST_DB_PASSWORD`.

Format the code before committing: `./mvnw spotless:apply`.

## Layout

```
src/main/java/uz/obo/platform
├── catalog                 one business module
│   ├── api                 CatalogController, request parsing, response records
│   ├── application         CatalogService — the use cases
│   ├── domain              Product, Packaging, PricingRules, Offer, PriceQuote ... plain Java
│   └── infrastructure      JPA entities and queries behind CatalogRepository
└── common
    ├── error               ErrorCode — every error the API can return, in one place
    ├── money               Uzs
    ├── page                PageQuery, PageResult
    └── web                 request id, response headers, error responses, query string checks
src/main/resources
├── application.yml
└── db/migration            Flyway migrations; V1 is the schema of the running system
```

To find a business rule, open the module's `domain` package: `PricingRules` is the pricing rule,
`Packaging` is the packaging rule, and each has a test of the same name.

## Database

`db/migration/V1__baseline.sql` is the schema of the running system: 41 tables, produced by applying
its 21 migrations to an empty PostgreSQL 16 and dumping the result. Flyway is **off** unless the
`local` or `test` profile is active, because until cut-over the running system owns the shared
schema. The application itself only validates on startup that its mappings fit the schema.

## Catalog API: behaviour kept from the running system

The module was written from the running system's code and tests so both can serve the same paths.
Kept on purpose: the response shapes, retail-only prices, the search rules (any name, SKU or barcode;
case-insensitive; `%` and `_` literal), ordering by Russian name, default page size 24, the
one-million-row paging limit, rejection of unknown or repeated query parameters, the error shape with
a request id, and the response headers.

Known differences:

| Case | Running system | This backend |
|---|---|---|
| `POST`/`PUT`/… on a catalog path | 403 `AUTH_NOT_IMPLEMENTED` | 405 `METHOD_NOT_ALLOWED` |
| Line total above the 64-bit limit in a price quote | 400 `INVALID_MONEY` | 400 `MONEY_OVERFLOW` |
| URL the HTTP server itself cannot parse | JSON error | The server's bare 400 response |
| `/api/health`, `/api/ready`, `/api/capabilities` | Served | Not served; stay with the running system |

Not done yet: comparison of both implementations on a copy of production data (step 3 of the
migration method). That must pass before any traffic is switched.
