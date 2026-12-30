# Migration plan

The current system (Node.js / Fastify / Prisma, React) stays in production until the new one has
replaced it. Both use the **same PostgreSQL database and the same HTTP API**, so traffic can move one
route group at a time and can move back.

## Method

1. **Contract first.** Write the OpenAPI contract of a module from the behaviour of the current system.
2. **Port the rules.** Re-implement the module in Java; port the existing tests as the acceptance suite.
3. **Shadow.** Run both implementations against a copy of production data; compare responses.
4. **Switch.** Route that module's paths to the new backend in Caddy. Keep the old route as rollback.
5. **Remove.** Delete the old module once the new one has run cleanly.

## Order

| # | Module | Why this order | Status |
|---|---|---|---|
| 0 | Foundation: repository, docs, CI, schema baseline, frontend shell | Everything else builds on it | Done |
| 1 | Catalog (public read) | Read-only, no money movement, most traffic | Built and tested, with the three reads at the signed-in viewer's prices (`/api/catalog/...`); shadow comparison and switch not done |
| 2 | Identity | Every protected module needs it | Sign-in, session, sign-out, registration, password change, own profile and account management by the administrator (list, create, enable/disable, wholesale approval, password reset) and staff roles and permissions (roles, employees, access check, customer look-up, record of changes) built and tested |
| 3 | Catalog management, import, media | Admin writes for module 1 | Products and categories for the administrator (list, read, create, change, delete; nine endpoints) and a product's picture (upload, re-encoding to WebP, storage in a local directory, serving at `/api/media/{key}`) and the import of products from a CSV or XLSX file (template, review, apply; three endpoints) built and tested. Image storage on S3 is not ported (production uses a local directory). The customer-priced catalog reads (`/api/catalog/products…`) and personal prices come with module 6 |
| 4 | Ordering: quote, checkout, orders | Core revenue path; needs 1–2 | Checkout context, cart quote, order submission (idempotent, re-priced at submit) and guest order look-up built and tested, and so is the customer's order history (list, one order, its payment QR). For the staff: the overview, the list of orders, one order, its packing sheet, the change of status and corrections (quantities, lines taken out, lines gathered) are built and tested, so an order can be taken from new to completed; sales at the counter and returns not yet |
| 5 | Payment and finance | Depends on orders | Customer side of the payment step built and tested: opening it on submit, showing it, serving the verified QR image, finishing it into an order. Finance for the administrator built and tested with its screens (ten endpoints): recording a completed order as paid for (in full, in part, on credit; idempotent per operation), a debt from before these records, payments of a debt (towards a recorded order or none), adjustments and corrections of payments, and reading an order's money, the customers with what each owes, one customer's account and payments. Not yet: the customer's own view, QR upload and activation by the administrator |
| 6 | Customer profile, price overrides | — | Personal prices for the administrator (list, agree or change, withdraw; three endpoints) built and tested, with their screen in the staff workspace. The customer's profile for the administrator (read, correct the name or the phone number; two endpoints) built and tested, with its screen in the staff workspace |
| 7 | Inventory | Currently switched off in production (`inventoryEnabled: false`) | — |
| 8 | Settings, exports, notifications, audit | — | — |
| 9 | Admin and staff frontend | After the APIs they use | Started: staff sign-in, password change, the workspace frame; for the administrator: customer and employee accounts, employees, roles and the record of changes, products (list with filters, the product form with its picture, archive, delete, import from a CSV or XLSX file), categories, and for each customer their profile and the prices agreed with them (both reached from the customer's row in the list of accounts), and the orders: the list with its filters, one order with its next step and cancelling, correcting its lines, and the packing sheet to print (employees whose roles let them see orders get the section too, to read). Not yet: everything whose API is not built (payments, stock). The workspace now works the way a phone's settings do (a list of sections, grouped lists, switches, a back link on every page; see `ARCHITECTURE.md`): every screen of it is built in that form, and accounts, employees, roles and categories are lists of single rows that unfold their actions. Next: the screens of the backend modules still to come, each in the same form |
| 10 | Cut-over: Flyway owns the schema, old code archived | — | — |

## What is already known about the current system

- 122 method + URL pairs in 17 route files; 41 tables; 21 SQL migrations.
- Production served 303 products in 8 categories when this plan was written. On 28 December 2026
  its public API listed 248 products on sale in 9 categories (archived products are not listed, so
  the two numbers may count different things). Default language is Uzbek (Cyrillic).
- The reference code is the branch `codex/obo-astra` on the owner's computer, not the branch
  checked out in its main folder (see [HANDOFF.md](HANDOFF.md)).
- Production runs code that is newer than the newest branch on GitHub (payment checkout pages).
  That code exists on the owner's computer only and must be pushed before work on modules 4–5 starts.

## Risks

| Risk | Mitigation |
|---|---|
| Behaviour differs between old and new implementation | Contract tests + shadow comparison before every switch |
| Money rounding differs | One `Uzs` type, half-up rule ported with its test vectors |
| Schema drift while both systems run | Old system owns migrations until cut-over; baseline is re-captured before each module |
| The running system lets employees with catalog permissions manage the catalog when its `v5` switch is on; production runs with it off | Ported as production runs it: the administrator only. Permission-based access for employees is decided together with the staff workflows of modules 4–7, not silently enabled |
| An import reviewed by one system and applied by the other | Reviews are stored in the running system's shape; applying its rows is tested, the reverse direction is not: switch the three import endpoints together |
| A large import is slow when the application's database user may not `ANALYZE` the catalog tables (see backend/README, "Product import") | Check the user's rights before the import endpoints are switched; import in files of a few hundred rows until then |
| Sessions break at the identity switch | Same session table and cookie; switch in a quiet hour with rollback route |
