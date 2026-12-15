# Backend

Java 21 · Spring Boot 4 · Maven · PostgreSQL 16 · Spring Data JPA · Flyway · JUnit

One Spring Boot application, split into business modules. The structure and its rules are in
[../docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md); the order in which modules replace the running
system is in [../docs/MIGRATION_PLAN.md](../docs/MIGRATION_PLAN.md).

**Status:** implemented and tested: the public catalog (4 endpoints), the customer side of identity
(6 endpoints: sign-in, session, sign-out, registration, password change) and the start of ordering
(2 endpoints: checkout context and cart quote). Nothing is deployed.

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
| `OBO_APP_ORIGIN` | none; `http://localhost:5173` with `local` | The shop's browser origin, e.g. `https://obo.markets`. Required: the application does not start without it |
| `OBO_SECURE_COOKIES` | `true`; `false` with `local` | `false` only for plain-HTTP local development |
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
| `Argon2PasswordHasherTest` | Password hashes made by the running system verify here |
| `CatalogApiIT`, `AuthApiIT`, `AccountApiIT`, `CheckoutApiIT` | The APIs end to end against PostgreSQL |
| `*ContractIT` | Real responses match the files in [../api/openapi](../api/openapi) |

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
├── ordering                checkout: guest context, cart quote (orders themselves come next)
│   ├── api                 CheckoutController
│   ├── application         CheckoutService, CheckoutQuote
│   ├── domain              CartItem, Fulfillment, Buyer, CheckoutContext ... plain Java
│   └── infrastructure      JPA entities, request limiter
├── identity                accounts and sign-in sessions
│   ├── api                 AuthController, SessionInterceptor (origin, session and CSRF checks)
│   ├── application         AuthService, @RequireSession, AuthSettings
│   ├── domain              Account, Session, PhoneNumber, SessionToken ... plain Java
│   └── infrastructure      JPA entities, Argon2 password hashing, attempt limiter,
│                           the bundled list of common passwords
└── common
    ├── error               ErrorCode — every error the API can return, in one place
    ├── money               Uzs
    ├── pack                SaleUnit, PackType — the shop's units, used by every module
    ├── contact             PhoneNumber
    ├── security            Tokens — random tokens and their hashes
    ├── page                PageQuery, PageResult
    ├── transaction         SerializableTransactions — retry on collision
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

## Sign-in: shared with the running system

Both systems use the same `users`, `auth_sessions` and `auth_rate_limit_buckets` tables and the same
cookie, so a customer signed in through one is signed in through the other, and attempts are limited
across both. What makes that work, and must not change before cut-over:

- the session token is 32 random bytes as 43 URL-safe characters; only its SHA-256 is stored;
- the cookie is `__Host-obo_session` (HttpOnly, Secure, SameSite=Lax, Path=/);
- a session ends 8 hours after sign-in, after 30 idle minutes, when revoked, and when the account is
  disabled or its credentials change;
- passwords are Argon2id with 64 MiB, 3 passes, 1 lane; a stored hash with other parameters is refused;
- sign-in allows 5 attempts per account and 30 per client address in 15 minutes; registration
  3 per phone number and 6 per address; password change 5 per account;
- customer passwords: 6 to 128 characters, not one of the 100 000 most common passwords
  (`identity/common-passwords.bin`, byte-identical to the running system's file), not the phone
  number; staff passwords: 12 to 128 characters;
- changing a password ends every session of the account and starts a new one.

To protect a controller method, mark it `@RequireSession` and take an `AuthenticatedSession`
parameter; `SessionInterceptor` then enforces origin, session and CSRF token in that order.

Known differences from the running system:

| Case | Running system | This backend |
|---|---|---|
| Session cookie | `Expires` only | `Max-Age` and `Expires` (same moment) |
| Request body larger than 16 KB | 413 | Read up to the server's limit, then validated |
| Client address behind the proxy | Trusted proxy ranges from its configuration | Tomcat's defaults (private ranges) via `server.forward-headers-strategy` |

Not built yet in this module: the profile endpoints, account management by the administrator
(create, enable, reset password, wholesale approval), staff roles and permissions.

## Checkout: what is ported and what is not

The running system has two modes. Production runs with its newer mode switched off
(`v5Enabled: false`, `inventoryEnabled: false`), so this backend implements the mode production
uses: guests may check out, stock variants are not sold (a cart line that names one is answered as
unavailable), and a customer's fulfillment details are taken as sent.

Module rule in practice: `ordering` prices carts only through `catalog.application.CartPricing` and
reads who is signed in only through `identity.application`.

Not built yet: submitting a quote as an order, the payment QR step, order history, and everything
an administrator does with orders.
