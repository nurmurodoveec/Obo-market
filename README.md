# Obo Platform

Wholesale and retail confectionery marketplace — https://obo.markets.

This repository is the structured rebuild of Obo: a **Java 21 / Spring Boot** backend and a
**React / TypeScript** frontend. It replaces the first-generation code base step by step, module by
module, while the current system keeps serving customers.

| Part | Stack | Status |
|---|---|---|
| [`frontend/`](frontend) | React 19, TypeScript, Vite, React Router, TanStack Query, Zod, CSS Modules | Catalog slice: home, catalog, product page |
| [`backend/`](backend) | Java 21, Spring Boot 3, PostgreSQL, Flyway, JUnit 5 | Not started — see [backend/README.md](backend/README.md) |
| [`database/`](database) | PostgreSQL 16 schema baseline | Baseline captured from the running system |
| [`api/`](api) | OpenAPI contracts | Catalog contract |
| [`docs/`](docs) | Architecture, migration plan, decisions | — |

## Start here

1. [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — how the system is put together and why.
2. [docs/MIGRATION_PLAN.md](docs/MIGRATION_PLAN.md) — what moves from the old system, in which order.
3. [docs/CONTRIBUTING.md](docs/CONTRIBUTING.md) — branches, commits, code style, definition of done.

## Run the frontend

```bash
cd frontend
npm ci
npm run dev        # http://localhost:5173, forwards /api to http://127.0.0.1:8080
npm test           # unit and component tests
npm run lint && npm run typecheck && npm run build
```

Set `OBO_API_URL` to point the dev server at another API.

## Business rules that shape the code

- Money is whole Uzbek so'm, stored as 64-bit integers and sent as decimal strings. No floating point.
- Pack type **A**: box → block → piece; box and block are sold. Pack type **B**: box → piece; box and piece are sold.
- Wholesale prices belong to customers an administrator has approved — never to an order quantity.
- Prices and totals are always computed on the server.
- Four interface languages: Uzbek (Latin), Uzbek (Cyrillic), Russian, English.
