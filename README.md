# Obo Platform

Wholesale and retail confectionery marketplace — https://obo.markets.

This repository is the structured rebuild of Obo: a **Java 21 / Spring Boot** backend and a
**React / TypeScript** frontend. It replaces the first-generation code base step by step, module by
module, while the current system keeps serving customers.

| Part | Stack | Status |
|---|---|---|
| [`frontend/`](frontend) | React 19, TypeScript, Vite, React Router, TanStack Query, Zod, CSS Modules | Home, catalog and product page (at the signed-in customer's own prices), sign-in and registration, cart, checkout, the payment step, order confirmation, the customer's order history, account page and password change; the staff workspace (`/admin`): staff sign-in, the orders (list, one order with its next step, corrections, the packing sheet) and, for the administrator, the money (recording a completed order as paid for, what each customer owes and one customer's account), products with their picture and their import from a file, categories, accounts with each customer's profile and the prices agreed with them, employees, roles and the record of changes |
| [`backend/`](backend) | Java 21, Spring Boot 4, PostgreSQL, Spring Data JPA, Flyway, JUnit | Catalog (4 endpoints) and the same at the signed-in viewer's prices (3); sign-in, registration, password change, own profile (9); checkout context, cart quote, order submission, guest order look-up (4); the customer's payment step with its QR image (6); the customer's order history (5); orders as the staff read them, move them from status to status and correct them (7); finance for the administrator: settling a completed order, a debt from before these records, payments of a debt, adjustments, corrections of payments, and reading what was paid and what customers owe (10); the administrator's accounts, staff roles and permissions (17), customers' profiles (2), and products with their picture, categories, the import of products from a file and customers' personal prices (16); product photos (1) |
| [`api/`](api) | OpenAPI contracts | Catalog, identity, ordering and finance contracts, checked by the backend's tests |
| [`infra/`](infra) | Local infrastructure | Database init script for `docker compose` |
| [`docs/`](docs) | Architecture, migration plan, decisions, and [where the work stands](docs/HANDOFF.md) | — |
| [`tools/`](tools) | Checks against a running application (browser flows, layout sweep, HTTP smokes) and mutation checks | Run by hand before a merge; see [tools/checks](tools/checks/README.md) |

Nothing in this repository is deployed yet. https://obo.markets is still served by the
first-generation system.

## Start here

1. [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — how the system is put together and why.
2. [docs/MIGRATION_PLAN.md](docs/MIGRATION_PLAN.md) — what moves from the old system, in which order.
3. [docs/CONTRIBUTING.md](docs/CONTRIBUTING.md) — branches, commits, code style, definition of done.

## Run everything

```bash
docker compose up --build     # http://localhost:8081 — frontend, backend, database, sample catalog
```

## Work on one part

```bash
docker compose up -d db                       # PostgreSQL 16 on localhost:5432

cd backend                                    # see backend/README.md
OBO_DB_PASSWORD=obo ./mvnw spring-boot:run -Dspring-boot.run.profiles=local   # http://localhost:8080
./mvnw verify                                 # format, compile, unit + API + contract tests

cd frontend
npm ci
npm run dev                                   # http://localhost:5173, forwards /api to :8080
npm test                                      # unit and component tests
npm run lint && npm run typecheck && npm run build
```

Set `OBO_API_URL` to point the frontend dev server at another API.

## Business rules that shape the code

- Money is whole Uzbek so'm, stored as 64-bit integers and sent as decimal strings. No floating point.
- Pack type **A**: box → block → piece; box and block are sold. Pack type **B**: box → piece; box and piece are sold.
- Wholesale prices belong to customers an administrator has approved — never to an order quantity.
- Prices and totals are always computed on the server.
- Four interface languages: Uzbek (Latin), Uzbek (Cyrillic), Russian, English.
