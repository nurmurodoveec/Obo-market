# Architecture

## Goals

1. A team lead who has never seen the project can find any feature in under a minute.
2. Business rules live in one place, are named after the business, and are covered by tests.
3. The new system can replace the old one module by module with no downtime and no data migration.

## System overview

```
Browser ── HTTPS ──> Caddy ──┬─> frontend (static files)
                             └─> /api ──> backend (Spring Boot) ──> PostgreSQL 16
                                                └─> media storage (product photos, payment QR)
```

One deployable backend (a **modular monolith**), one database, one static frontend.
Micro-services are deliberately not used: one small team, one database, strong transactional needs
(orders, stock, payments). Module boundaries are enforced in code instead of over the network.

## Backend

Java 21, Spring Boot 4, Maven. Base package `uz.obo.platform`.

Every business capability is a **module** — a top-level package with the same four layers:

```
uz.obo.platform.<module>
├── api             REST controllers and request/response records. No business logic.
├── application     Use cases (services). Transactions start here.
├── domain          Entities, value objects, business rules. No Spring, no SQL.
└── infrastructure  Persistence (Spring Data JPA), external systems.
```

Rules:

- A module talks to another module only through that module's `application` layer.
- `domain` depends on nothing but the JDK. Business rules are plain Java and unit-tested without Spring.
- Controllers return records that match the OpenAPI contract in `api/openapi`.
- Money is `long` so'm in the domain (`Uzs` value object), `bigint` in the database, a decimal string in JSON.
- Errors leave the API in one shape: `{ "error": { "code": "...", "message": "...", "requestId": "..." } }`.
  Every code is listed in `common.error.ErrorCode`.

Modules, in migration order (endpoint counts are from the current system):

| Module | Responsibility | Endpoints today |
|---|---|---|
| `catalog` | Categories, products, prices, variants, import, media | 5 public + 16 management + 3 import + 1 variants + 2 media |
| `identity` | Sessions, registration, password policy, roles and permissions | 12 auth + 12 RBAC |
| `ordering` | Cart quote, checkout, orders, returns, seller orders | 17 + 2 + 5 |
| `payment` | Static payment QR, payment recording, settlements, customer ledger (built: the settlement of an order, debts from before, payments of debts, adjustments, corrections of payments and the finance reads) | 9 + 10 finance |
| `customer` | Customer profile, purchase history, customer price overrides | 3 |
| `inventory` | Stock, locations, movements, reconciliation | 15 + 3 |
| `settings` | Shop settings, exports, notifications, audit log | 7 |
| `common` | Shared kernel: error model, money, sale units, phone numbers, tokens, pagination | — |

Built so far: `catalog` (read side at retail prices and at the signed-in viewer's own, the administrator's products with their picture, categories, the import of products from a file, and the prices agreed with single customers), `identity` (sign-in, registration, own profile, account management by the administrator, staff roles and permissions, customers' profiles), `ordering` (context, quote, order
submission, guest look-up, the customer's payment step and order history, and for the staff the overview, the list of orders, one order, its packing sheet, the change of status and corrections), the part of `payment` that knows the
active payment QR and serves its verified image, and `media` (product photos: taking an upload in, re-encoding it as WebP, storing and serving it).

### Signed-in requests

`identity` owns accounts and sessions. A controller method that needs a signed-in user is marked
`@RequireSession` (optionally with roles; `@RequireStaff` is the administrator or an employee, whose
permissions the service then checks) and takes an `AuthenticatedSession` parameter. One
interceptor guards every `/api` call in a fixed order: a request that changes something must come
from the shop's own origin as JSON; a marked method needs a live session; a changing request with a
session must repeat that session's CSRF token. Controllers never read cookies or check tokens
themselves. See [adr/0004-sessions-compatible-with-the-running-system.md](adr/0004-sessions-compatible-with-the-running-system.md).

What staff may do is decided in one place. A staff operation of any module calls
`identity.application.StaffAccessService.requirePermission(tokenHash, permission)` as the first
step of its own transaction: it takes the shared permission lock, checks the session again under
lock and then the permission. The administrator passes every check; an employee what their active
roles allow; nobody anything by default. Changing roles takes the same lock exclusively, so no
operation is ever half authorised.

## Database

PostgreSQL 16. The schema is **kept as it is** during the migration: 41 tables, snake_case names.
`backend/src/main/resources/db/migration/V1__baseline.sql` is that schema, captured from the current
migrations, as the first Flyway migration. Until cut-over the old system owns schema changes, so Flyway
runs only for local and test databases; after cut-over Flyway owns the schema. The application always
validates on startup that its JPA mappings fit the schema it finds.

## Frontend

React 19 + TypeScript, built with Vite. Feature-first structure:

```
frontend/src
├── app        Application shell: providers, router, layout.
├── features   One folder per business feature (catalog, home, auth, cart, checkout, payment, orders, account, admin).
│   └── <feature>/  model.ts (API contract types) · api.ts · queries.ts · components/ · pages/
└── shared     Code with no business meaning: http client, money, i18n, theme, ui primitives.
```

Rules:

- A feature may import from `shared` and from another feature's public files; `shared` never imports a feature.
- Every API response is validated with Zod at the boundary (`shared/api/http.ts`); components trust their types.
- Server state lives in TanStack Query; URL state (filters, page) lives in the URL; no global store until one is needed.
- Styling: CSS Modules + design tokens in `shared/theme/tokens.css`. No colour literals in components.
- All text goes through `shared/i18n`; a test fails if a language misses a key or a placeholder.
- The staff workspace lives under `/admin` with its own frame (`app/layout/AdminLayout.tsx`), not the shop's header and footer. The layout is the gate: no staff session, or a temporary password, and no page renders. Pages get the session from it through `features/admin/workspace.ts`.
- The workspace is laid out the way a phone's settings are, and that is a rule for every new screen in it, not a look:
  - **Navigation.** The frame holds the list of sections. From 900px up it stays beside the page; on a phone `/admin` is that list, a section opens instead of it, and each page starts with a `BackLink` (`features/admin/ui`) named after where it leads. A section's first page passes `toTheSections`, which hides the link where the list is in view anyway. A page reached from more than one list is told which one in the link's `state` (see `HistoryPage`), never guesses it.
  - **The first page** (`AdminHomePage`) is about the person: who is signed in and as what, what they may do, language and theme, and signing out. The frame itself carries none of that.
  - **Lists and forms** come from `features/admin/Workspace.module.css`: `list` is one rounded group with hairlines between its rows, `fields` a group of rows with the label above the control, `check` a yes-or-no row drawn as a switch (still a checkbox to the keyboard and to a screen reader), `bar` the save row that stays above the bottom edge of a long form. A row that opens a page is one link over its whole width (see the product rows): its name comes from `aria-labelledby`, the rest of what it says from `aria-describedby`.
  - **Rows with actions** are `DisclosureRow`s (`features/admin/ui`): folded, a row is one button that says what the thing is, with its states as `Badge`s; a tap unfolds what can be done with it as `rowAction` rows (red for what takes something away), and a second tap folds it. One row is open at a time, the page holds which, and folding a row ends whatever was begun in it (a question, a form). A change still asks first, in the row. Accounts, employees, roles and categories all work this way; a new list should too, not grow a row of buttons per item.
  - **Touch.** Everything that can be tapped is at least 44px high, and a field's row has no padding of its own, so a tap anywhere in it lands on the label or the control.
  - **Colours** come from the workspace skin in `shared/theme/tokens.css` (`[data-skin='workspace']`, night and day): it gives the same token names other values, so components are written once and the shop is untouched. The brand orange is the only accent; red is kept for what cannot be undone.
- Roles, employees and the record of changes are in `features/admin/staff`. Every change there carries a reason and a confirmation (`ReviewFields`) and the version the screen was showing; when the API answers that the version is gone (`isOutOfDate`), the form closes, the list is read again and the reason is said above it.
- A temporary password is shown once, from component state only: never put one in a query cache, the address bar or storage.
- Products and categories for the administrator are in `features/admin/catalog`. The product form has its own page (`/admin/products/new`, `/admin/products/:id`); `model.ts` holds what it checks before sending (`checkProduct`: the same packaging and price rules the API enforces) and how a draft becomes a request (`productBody`). The form stays on the version it was opened on: a fresher copy arriving in the background never wipes what is being typed, and only `VERSION_CONFLICT` moves it on. The list's filter lives in the address and is carried to the form and back (`outcome.ts`).
- A product's picture is its own request (`components/ProductImage.tsx`), sent the moment a file is chosen and not with the form: the browser refuses what the API would refuse anyway (another kind of file, an empty one, more than 5 MiB), sends only the kind of file and its content, never the name it has on the device, and asks again by itself when the API answers `429 MEDIA_BUSY`. An upload moves the product to its next version; the page passes that on to the form without restarting it, so what was being typed stays and is saved on the new version.
- Importing products from a file is `features/admin/catalog/importing` (schemas, API client, queries) and `pages/ProductImportPage.tsx`, on the backend's two-step import: the file is reviewed, then exactly that review is saved. The page holds the chosen file and its review in component state only, sends the file's kind and content and never the name it has on the device, and refuses in the browser what the API would refuse anyway (another kind of file, an empty one, more than 5 MiB). A refused row is shown with its line in the file, the column as the file names it (`columnOf`) and what is wrong in words (`problemMessage`). When saving is refused because the review is of no more use (`isImportReviewSpent`: expired, products changed, not found), the page says why and offers to review the same file again; for anything else it keeps the review, and saving can be tried again with the same token, which the API answers with what was done the first time. A long review is shown fifty rows at a time.
- The prices agreed with one customer are `features/admin/catalog/personal-prices` (schemas, API client, queries, the row, the price field and the form for a new price) and `pages/PersonalPricesPage.tsx`, at `/admin/accounts/:customerId/prices`. The address names the customer's profile, as the API does; the page is reached from the customer's row in the list of accounts, which hands over the customer's name, whether they have wholesale prices and where the list was (navigation state, the way the product form gets `from`). Who the customer is is read from the profile (`useCustomerProfile`); the name from the list stands in until that answer is there. Whether the customer has wholesale prices is known only from the list (the profile does not say), so a page opened by its address alone cannot warn that the prices do not count yet. The list of prices names products by id only: each row reads its own product (`useManagedProduct`, shared with the product form's cache), and rows are shown twenty at a time so that no more than twenty products are asked for at once. A new price is three steps in one card: find the product, choose the package (only the ones the product has a price of its own for, `UNITS_OF`), type the price. A package that already has a price is changed on that price's version, never doubled. `leastPrice` says in the browser what the API would refuse with `INVALID_MONEY`. A refusal that means the page is behind (`VERSION_CONFLICT`, `NOT_FOUND`) ends what was begun, says so and reads the list again; any other is said where the change was made. A change the API could not fit in (`CATALOG_BUSY`) was not made and is sent again by itself.
- A customer's profile is `features/admin/customers` (schema, API client, queries, the form) and `pages/CustomerProfilePage.tsx`, at `/admin/accounts/:customerId/profile`, reached from the customer's row in the list of accounts. The form holds the name and the phone number; the reason and the confirmation are the same two fields every reviewed change in the workspace has (`ReviewFields`). `readPhone` (`shared/lib/phone.ts`) follows the backend's `PhoneNumber`: it tells whether the number that was typed is another number than the stored one, which is what warns that the customer will be signed out, and it refuses in the browser what the API would refuse. Nothing is sent while nothing is changed. The form is keyed by the profile's version, so a saved profile, or one read again after `CUSTOMER_PROFILE_STALE`, starts it over. A refusal about the number (`INVALID_PHONE`, `ACCOUNT_CONFLICT`) is said beside the number, any other under the form; typing takes it away. Saving answers with the profile as it is now, which replaces the cached one, and the list of accounts is read again because it shows the name and the number too.
- Tables that turn a code from outside into a text (`features/admin/errors.ts`, `features/auth/errors.ts`, the import's problems) are read with `own` (`shared/lib/own.ts`): only a table's own entries count, never what every object inherits.
- Staff endpoints may answer `409 RBAC_STALE` or `409 CATALOG_BUSY` when the API is busy; their queries ask again (`whenBusy` in `features/admin/queries.ts`).
- Product photos are optional everywhere: a section must look finished when the catalog has none (no empty frames, no stand-in pictures).
- The home page is assembled in `features/home/HomePage.tsx` from the hero and the sections in `HomeSections.tsx` (season picks, three steps, benefits, packs and the entry QR). The QR is a fixed matrix in `entryQr.ts`, pinned by a hash in its test; it opens the shop and is unrelated to the payment QR.

## Quality gates

| Check | Frontend | Backend |
|---|---|---|
| Format | Prettier | Spotless (google-java-format) |
| Static analysis | ESLint, TypeScript strict | compiler warnings as errors, ArchUnit for module rules |
| Tests | Vitest + Testing Library | JUnit; domain unit tests; API tests against a real PostgreSQL 16 |
| Contract | Zod schemas mirror OpenAPI | real responses validated against the OpenAPI file |

CI runs all of them on every pull request (`.github/workflows/ci.yml`).
