# Backend

Java 21 · Spring Boot 4 · Maven · PostgreSQL 16 · Spring Data JPA · Flyway · JUnit

One Spring Boot application, split into business modules. The structure and its rules are in
[../docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md); the order in which modules replace the running
system is in [../docs/MIGRATION_PLAN.md](../docs/MIGRATION_PLAN.md).

**Status:** 84 endpoints implemented and tested: the public catalog (4), the same catalog at the
signed-in viewer's prices (3) and product photos (1);
catalog management for the administrator (16: products with their picture 6, categories 4, the
import of products from a file 3, customers' personal prices 3); identity (sign-in, session,
sign-out, registration, password change and own profile 9; the administrator's five account
endpoints and the twelve of staff roles and permissions 17; customers' profiles 2); and ordering
(checkout context, cart quote, order submission and guest order look-up 4; the customer's payment
step 6; the customer's order history 5; and for the staff who handle orders 7: reading them,
moving them from one status to the next and correcting them); and finance for the administrator
(10: recording a completed order as paid for, a debt from before these records, payments of a
debt, adjustments and corrections of payments, and reading what was paid and what customers owe).
Nothing is deployed.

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
| `OBO_SESSION_TTL_SECONDS` | `28800` | A session ends this long after sign-in (300 to 86400). Must equal the running system's `SESSION_TTL_SECONDS` |
| `OBO_SESSION_IDLE_SECONDS` | `1800` | A session ends when unused this long (60 to 3600, not above the lifetime). Must equal the running system's `SESSION_IDLE_SECONDS` |
| `OBO_PAYMENT_QR_APPROVED_SHA256` | empty | SHA-256 (64 hex digits) of the payment QR image the owner approved. Empty keeps the payment step off |
| `OBO_MEDIA_LOCAL_ROOT` | empty | Absolute directory with the stored images (the running system's `MEDIA_LOCAL_ROOT`). Empty means no image storage: image requests answer 503 |
| `OBO_DB_STATEMENT_TIMEOUT_MS` | `5000` | The longest one statement may take, a wait for a lock included (see "Time limits") |
| `OBO_DB_CONNECTION_TIMEOUT_MS` | `3000` | The longest a request waits for a database connection |
| `PORT` | `8080` | HTTP port |

Health for containers and load balancers: `GET /actuator/health`.

### Time limits

Taken from the running system (`db/client.ts` and each repository's `$transaction` options), so
that while the two share a database neither waits where the other gives up:

| Limit | Value | When it is passed |
|---|---|---|
| One statement, a wait for another transaction's lock included | 5 s (`statement_timeout`, set on each connection; the database's configuration is not touched) | PostgreSQL cancels it; `500 INTERNAL_ERROR` |
| Waiting for a connection from the pool of ten | 3 s | `503 DATABASE_UNAVAILABLE` |
| A transaction of sign-in, sessions, accounts | 10 s (`spring.transaction.default-timeout`) | Its next statement is refused; `500 INTERNAL_ERROR` |
| A transaction of orders, staff, customers' profiles | 20 s (`SerializableTransactions`) | The same |
| A transaction of the catalog and the import | 30 s (`SnapshotTransactions`) | The same |

A transaction that ran out of time is not run again: only a collision is. `TimeLimitsIT` tries the
first and the transaction limits on PostgreSQL with a second connection holding a lock.

Not ported: the running system also ends a whole request after ten seconds (`requestTimeout`).
And one consequence to know: the commit of a large import checks every product's prices, and
where the database user may not `ANALYZE` (see "Product import") that took 10 to 23 seconds when
measured; with the statement limit such an import now fails instead of being slow. The running
system has the same limit; whether its large imports fail was not tried.
The owner decided on 28 December 2026 to keep it so: the import gets no longer limit than the
running system gives.

## Test

```bash
./mvnw test      # unit and architecture tests; no database needed
./mvnw verify    # everything below; needs PostgreSQL
```

`./mvnw` needs a JDK 21 as `JAVA_HOME`. On Windows two tests of `LocalImageStoreTest` are reported
as skipped: an ordinary account may not create the symbolic links they need.

`verify` compiles with warnings as errors, checks formatting, and runs:

| Tests | What they prove |
|---|---|
| `*Test` in `domain`, `common` | Business rules: money, packaging, pricing, names |
| `CatalogParamsTest` | Every accepted and rejected form of a request parameter |
| `ArchitectureTest` | The layer and module rules of ARCHITECTURE.md |
| `Argon2PasswordHasherTest` | Password hashes made by the running system verify here |
| `CatalogApiIT`, `AuthApiIT`, `AccountApiIT`, `CheckoutApiIT` | The APIs end to end against PostgreSQL |
| `CatalogManagementApiIT` | The administrator's products and categories end to end: every rule of the bodies, versions, the audit log |
| `ProductImageApiIT`, `PhotoEncodingTest`, `ProductPhotosTest` | A product's picture: what is accepted, how it is re-encoded and stored, what is kept when something fails |
| `RetryingTest` | Transactions the database refused for colliding are run again, five times at most |
| `*ContractIT` | Real responses match the files in [../api/openapi](../api/openapi) |

Integration tests (`*IT`) use the database `obo_test` on `localhost:5432` (user and password `obo`),
which `docker compose up -d db` provides. They build the schema with Flyway and roll back every row
they write. Point them elsewhere with `OBO_TEST_DB_URL`, `OBO_TEST_DB_USER`, `OBO_TEST_DB_PASSWORD`.

Format the code before committing: `./mvnw spotless:apply`.

## Layout

```
src/main/java/uz/obo/platform
├── catalog                 one business module
│   ├── api                 CatalogController, AdminProductController, AdminCategoryController,
│   │                       AdminProductImportController, request parsing, response records
│   ├── application         CatalogService, CatalogManagementService, CatalogImportService —
│   │                       the use cases
│   ├── domain              Product, Packaging, PricingRules, Offer, PriceQuote ... plain Java;
│   │                       management/ holds what the administrator saves (drafts, the name rule),
│   │                       importing/ the rules of an import file (sheet, review, plan)
│   └── infrastructure      JPA queries behind CatalogRepository; plain SQL behind
│                           CatalogAdministration and CatalogImports; the CSV and XLSX readers
├── ordering                checkout: guest context, cart quote, placing an order
│   ├── api                 CheckoutController, OrderController
│   ├── application         CheckoutService, OrderService, CheckoutQuote, SubmitResult
│   ├── domain              CartItem, Fulfillment, Buyer, StoredQuote, OrderReceipt ... plain Java
│   └── infrastructure      JPA entities, order SQL, request limiter
├── payment                 the shop's payment QR: whether it is on, and its verified image;
│   │                       finance: settlements of orders and what customers owe
│   ├── api                 FinanceController, FinanceRequests (what a request must look like)
│   ├── application         FinanceService: the idempotent recording and the reads
│   ├── domain              Finance (records), FinanceRecords (what is kept, as an interface)
│   └── infrastructure      JdbcFinanceRecords: plain SQL
├── media                   product photos: taken in, re-encoded as WebP, stored in a directory, served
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
    ├── text                Whitespace, StandardUuid — reading text the way the running API does
    ├── upload              UploadedFile — a file sent as base64 inside a JSON body
    ├── page                PageQuery, PageResult
    ├── transaction         SerializableTransactions, SnapshotTransactions — retry on collision
    └── web                 request id, response headers, error responses, query string checks
src/main/resources
├── application.yml
└── db/migration            Flyway migrations; V1 is the schema of the running system
```

To find a business rule, open the module's `domain` package: `PricingRules` is the pricing rule,
`Packaging` is the packaging rule, `importing.ImportSheet` is what an import file may hold, and
each has a test of the same name.

## Database

`db/migration/V1__baseline.sql` is the schema of the running system: 41 tables, produced by applying
its 21 migrations to an empty PostgreSQL 16 and dumping the result. `V2__reference_rows.sql` adds
the two single-row settings records those migrations insert. Flyway is **off** unless the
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

## Catalog management: what is ported and what is not

Nine endpoints for the signed-in administrator, at the running system's addresses and with its
bodies, answers, error codes and wording (contract: [catalog.yaml](../api/openapi/catalog.yaml)):

| Endpoint | What it does |
|---|---|
| `GET /api/admin/products` | Every product, on sale or archived; `query`, `category`, `active` |
| `GET /api/admin/products/{id}` | One product with both price lists and its `version` |
| `POST /api/admin/products` | Add a product (body up to 64 KiB) |
| `PATCH /api/admin/products/{id}` | Replace its details and both price lists |
| `DELETE /api/admin/products/{id}` | Remove an archived product that was never ordered |
| `GET /api/admin/categories` | Every category, shown or hidden, with its number of products |
| `POST /api/admin/categories`, `PATCH`/`DELETE /api/admin/categories/{id}` | Add, change, remove an empty one |

How it works:

- **One transaction per request, one picture of the data.** `CatalogManagementService` runs every
  operation through `SnapshotTransactions` (repeatable read). The first step inside is
  `StaffAccessService.requireAdministrator`: the session is checked again under lock, so a session
  ended a moment ago changes nothing. When the database refuses a transaction for colliding with
  another, it is run again, five times at most; then the answer is `409 CATALOG_BUSY`.
- **Versions.** A change names the `version` it was decided on. Whoever saves second gets
  `409 VERSION_CONFLICT` and nothing is saved.
- **What a product must be** is checked before the database is asked: `Packaging` (type A: blocks ×
  pieces per block = pieces per box; type B: no blocks) and `ProductDraft` (both price lists price
  exactly the packages of the pack type, and a single piece is worth at least one so'm after
  rounding). The database checks the same again at commit, in its own trigger.
- **Names.** Something new needs its Uzbek (Latin) name. A record stored without one can still be
  saved while its names stay as they are; any change of names needs it (`CatalogNames`).
- **Personal prices are not touched.** A pack type cannot change, and a package cannot grow, while a
  customer's personal price would no longer fit: `409 OVERRIDE_INCOMPATIBLE`.
- **Audit.** Every change writes the record before and after to `audit_log`, entity type `CATALOG`,
  in the shape the running system writes.

Measured on the packaged application with one administrator session: six parallel creations of one
SKU gave one `201` and five `409 CATALOG_CONFLICT`; six parallel updates on one version gave one
`200` and five `409 VERSION_CONFLICT`; deleting a category while products were being put into it
never left a product without its category (`409 CATEGORY_IN_USE` or
`409 CATALOG_REFERENCE_CONFLICT`). Parallel reads on one session collide on the session row and
are retried: none of 120 requests from 8 parallel readers was answered `CATALOG_BUSY`, 10 of 240
from 16 were. A client should repeat a read that is answered `CATALOG_BUSY`.

An archived product may have been stored without prices (the database asks for them only while a
product is on sale). The API shows it with empty price lists; saving it needs prices like any other.

The running system can also let employees with catalog permissions in (its `v5` switch, off in
production); here it is the administrator only.

## The catalog at the viewer's prices

Three reads at the running system's addresses, with the public catalog's answers
(`PricedCatalogController`, `CatalogService`, `CatalogViewer`):

| Address | Answer |
|---|---|
| `GET /api/catalog/products` | A page of the products on sale; the public catalog's parameters |
| `GET /api/catalog/products/{id}` | One product on sale |
| `GET /api/catalog/products/{id}/price?unit=&quantity=` | What that quantity of one package costs |

Who sees which prices, as in the running system (`db/catalog-management.ts`, `listCatalog`):

| The request carries | Prices |
|---|---|
| No session cookie | Retail |
| The session of a customer approved for wholesale prices | Wholesale, and for each package the customer has a personal price for, that price. A piece that has no price of its own is worked out from the box price the customer pays |
| The session of a customer who is not approved, of an employee, of the administrator | Retail. A personal price on record for a customer who is not approved is not used |
| A session cookie that is not live (ended, signed out, unknown, sent twice) | `401 UNAUTHENTICATED`; never read as a guest |
| The session of a user who must first change a temporary password | `403 PASSWORD_CHANGE_REQUIRED` |
| The session of a customer's account that has no customer record | `403 FORBIDDEN` "Customer access is unavailable" |

The public catalog (`/api/products`) ignores the cookie and always answers at retail prices.

Packages are listed in the order the shop lists them for the product (`allowedUnits`), as the
running system lists them here; the public catalog lists the box first. A product that is not on
sale is `404 NOT_FOUND` "The catalog record was not found" for all three.

A method that anyone may call and that answers a signed-in user differently is marked
`@SessionIfPresent` and takes an `Optional<AuthenticatedSession>` (`identity.application`).

One known difference from the running system:

| | Running system | Here |
|---|---|---|
| The session during the read | Checked once before the read and again inside its transaction, with the account's and the session's rows locked | Checked once before the read; nothing is locked. An approval or a sign-out that lands between the check and the read is not seen by that one request. Locking for every read is what made one page's parallel requests collide (see "Catalog management") |

`PricedCatalogApiIT` (27 tests) covers every row of the table through HTTP on PostgreSQL. Not
tried: the two systems answering the same requests on the same data.

## Personal prices

Three endpoints for the administrator, at the running system's addresses and with its bodies,
answers and error codes (`catalog.domain.management.PersonalPrices`, `JdbcPersonalPrices`):

| Endpoint | What it does |
|---|---|
| `GET /api/admin/customers/{customerId}/price-overrides` | One customer's personal prices, by product and package |
| `PUT /api/admin/customers/{customerId}/price-overrides/{productId}/{unit}` | Agree a price (`version: null`) or change it (`version`: the one it has) |
| `DELETE /api/admin/customers/{customerId}/price-overrides/{productId}/{unit}` | Withdraw it (`{version}`) |

`customerId` is the customer's profile (`customers.id`), not the account they sign in with. A
personal price is what that customer pays for that package once they are approved for wholesale
prices; the checkout already read these prices, this is where they are kept.

- **Which packages.** Only one the product has a price of its own for: the box of any product, the
  block of a type-A product, the piece of a type-B one (`400 UNSUPPORTED_UNIT` otherwise).
- **How little.** The price of the package that holds the pieces must leave a piece worth at least
  one so'm after rounding (`400 INVALID_MONEY`): the same rule the price lists follow
  (`PersonalPrice.requireAllowed`), and the database checks it again at commit.
- **Versions.** A first agreement names no version, a change names the one the price has; anything
  else is `409 VERSION_CONFLICT` and nothing is saved.
- **Audit.** `CATALOG_OVERRIDE_SET` and `CATALOG_OVERRIDE_DELETED`, with the price before and after,
  in the shape the running system writes.
- **Against a change of the product at the same moment.** A product's packaging cannot change
  while a personal price would no longer fit, and a personal price must fit the packaging. Each
  transaction sees its own picture of the data, so the two checks could pass each other by. To
  prevent that, agreeing a price writes to the product's row (nothing in it changes): the database
  then stops whichever of the two comes second, and `SnapshotTransactions` runs it again on what
  is true by then. `PersonalPriceOrderingIT` tries both orders with two connections.

Measured on the packaged application with one administrator session: six first agreements of one
price at once gave one `200` and five `409 VERSION_CONFLICT`; six changes on one version, one `200`
and five `409 VERSION_CONFLICT`; six withdrawals, one `200` and five `404`. In 40 rounds of a box
price of 30 so'm being agreed while that product's box grew from 60 to 100 pieces, the two never
both went through: 37 times the price was agreed and the product was answered
`409 OVERRIDE_INCOMPATIBLE`, 3 times the box grew and the price was answered `400 INVALID_MONEY`.

The customer's profile at the neighbouring address (`/api/admin/customers/{customerId}/profile`)
is described under "A customer's profile, as the administrator corrects it" below.

A difference from the running system, from reading its code (`db/catalog-management.ts`,
`setOverride`), not from running the two side by side: it works at the same isolation level and
only reads the product before storing a price. Whether a price and a change of packaging can pass
each other by there was not tried; here they cannot.

## Product photos

`POST /api/admin/products/{id}/image` gives a product a new picture; `GET /api/media/{key}` serves
it to anyone. Both are at the running system's addresses, with its body
(`{filename, contentBase64, version}`), answers, limits and error codes.

What happens to an upload (`media.application.ProductPhotos`, `catalog.application.
CatalogManagementService.replaceImage`):

1. The session is checked in a transaction of its own, so nobody but the administrator makes the
   server decode a picture.
2. At most two uploads are worked on at once; a third is answered `429 MEDIA_BUSY`.
3. The file name must end in `.jpg`, `.jpeg`, `.png` or `.webp`; the base64 must be the one
   canonical spelling of a file of at most 5 MiB.
4. `ImageIoPhotoEncoder` decides from the bytes what the picture is, refuses anything over 40
   megapixels before decoding it, refuses a decoder warning (a truncated file) and an animation,
   scales the picture down to fit 2000 × 2000 without ever enlarging it, turns it the way the
   camera was held (EXIF orientation of a JPEG), and encodes it as lossy WebP at quality 85.
   Nothing of the uploaded file itself is kept.
5. The WebP is written under a new random key (`<uuid>.webp`), readable by the application's user
   only, and never written over.
6. In one transaction the product gets the new address and its version goes up, `product_images`
   keeps the one picture, and the audit log gets `CATALOG_IMAGE_REPLACED`.
7. If the application refuses that step (the product changed, is gone, the session ended), the new
   file is removed. After any other failure the change may have been saved, so the file stays.

A replaced picture's file is not deleted: its address was handed out with "keep for good" caching.

The JDK reads and writes neither WebP; `com.github.usefulness:webp-imageio` adds both to ImageIO
and carries libwebp as native code for Linux (glibc), macOS and Windows. It brings
`kotlin-stdlib` with it. The Docker image (`eclipse-temurin:21-jre`) is glibc-based and works; an
Alpine (musl) image would not.

Differences from the running system, which uses sharp/libvips:

| Case | Running system | This backend |
|---|---|---|
| CMYK JPEG | Converted | `400 INVALID_IMAGE` (the JDK's JPEG reader does not decode it) |
| Orientation note in a PNG or WebP | Applied | Ignored; only a JPEG's is applied |
| Scaling filter | Lanczos | Halving, then bicubic: same size, pixels differ slightly |
| JPEG or PNG over 24 megapixels | Decoded whole | Decoded at every second pixel, to bound memory |
| Image storage on S3 | Supported | Not ported; production stores in a local directory |

Memory: an upload of a 40-megapixel WebP is decoded whole. By arithmetic (two copies of 40 million
pixels at four bytes each; not measured) that is roughly 300 MB of heap for a moment; two uploads at
once are the most the application takes on.

Measured on the packaged application: a 12-megapixel phone JPEG held sideways (677 KiB) was stored
as an upright 1500 × 2000 WebP of 19 KiB and served with `Cache-Control: public, max-age=31536000,
immutable`; of six uploads sent at once on one version one was stored, one got
`409 VERSION_CONFLICT` and four `429 MEDIA_BUSY`, and exactly one new file was left on disk.

## Product import

Three endpoints at the running system's addresses, with its bodies, answers, limits and error
codes: `GET /api/admin/products/import/template`, `POST .../import/preview`
(`{filename, contentBase64}`) and `POST .../import/apply` (`{previewToken}`). An import is two
steps on purpose: the administrator first sees, row by row, what a file would do, and then applies
exactly that.

Review (`catalog.application.CatalogImportService.review`):

1. The session is checked in a transaction of its own, so nobody but the administrator makes the
   server unpack a spreadsheet.
2. `UploadedSheets` reads at most two files at once; a third is answered `429 IMPORT_BUSY`. The
   base64 must be the one canonical spelling of a file of at most 5 MiB.
3. `SpreadsheetFiles` turns the file into lines of text: `CsvLines` for `.csv` (UTF-8, quoted
   cells, any line ending), `XlsxArchive` + `XlsxSheet` for `.xlsx` (see below). Lines that hold
   nothing are left out; every line keeps its number in the file.
4. `ImportSheet` (domain) checks the column names against the template and every row against the
   rules of a product, reporting every problem of a row at once with the field it is about.
5. `ImportReview` (domain) compares the rows with the catalog in one transaction: unknown
   category, missing Uzbek name, create or update. Names a row leaves empty are filled in from
   the stored product, and the product's version is remembered.
6. Only if no row is refused, the reviewed rows are stored in `catalog_import_previews` under the
   SHA-256 of a random token, for fifteen minutes, bound to the administrator and to the
   credential version of the sign-in.

Apply (`CatalogImportService.apply`), one transaction:

1. The review is locked by its token hash. Someone else's, or one from before a password change,
   is `404`; an expired one `409 IMPORT_EXPIRED`; one already applied answers what it did.
2. `ImportPlan` (domain) looks again at everything the review relied on: every product still at
   the reviewed version (or still absent), every category still there, customers' personal
   prices still fitting the new packaging. Anything else ends the import with nothing saved.
3. `JdbcCatalogImports.write` saves all products, prices and audit lines
   (`CATALOG_PRODUCT_IMPORTED_CREATE` / `_UPDATE`) in a handful of batched statements.
4. The review is marked applied with its result (`CATALOG_IMPORT_APPLIED`). The database itself
   refuses any later change to an applied review.

How long a large import takes. The schema checks the prices of every touched product again at
commit, one row at a time (`obo_catalog_prices_trigger`). A database connection that has already
run that check on a small catalog keeps the plan it made then, which reads the whole price table
for each row. Measured on the packaged application against PostgreSQL 16, with two pooled
connections that had each served small imports first: creating 2000 products took 10.0 s and
changing them 23.1 s. For an import of 100 products or more, `JdbcCatalogImports` therefore runs
`ANALYZE products` and `ANALYZE product_prices` inside the transaction, which makes the database
plan the check for the tables as they now are; the same two steps then took 2.1 s and 1.8 s.
`ANALYZE` needs the tables' owner (or the `MAINTAIN` privilege); for any other user PostgreSQL
skips it with a warning and the import is merely slow. Which user production connects as was not
checked. The running system has the same check and no such step; it was not measured.

What a file can and cannot do: it sets packaging, both price lists, category and names. Whatever
a row leaves empty stays as stored (barcode, each name, the packages on sale while the pack type
stays, the piece price of a type-B product). It cannot change descriptions or pictures, and
cannot archive or delete; a new product is created on sale.

Reading XLSX without a library. An uploaded workbook is a ZIP of XML written by anyone, so it is
read by hand (`XlsxArchive`), accepting only the plainest kind: one disk, no encryption, parts
stored or deflated, every size and checksum stated and true, no part named twice, no byte that
belongs to no part, at most 256 parts, 12 MiB a part, 32 MiB in all, and no part unpacking to
more than 200 times its packed size. Macros, embedded objects and links to other files are
refused by name; XML that declares a document type or an entity, points outside the workbook,
or is not UTF-8 is refused. `XlsxSheet` then reads the one worksheet with the JDK's streaming
XML reader (document types off): a cell is text or a whole number; a formula, a date (a number
with a date format), a true/false or error value, or a number with a fraction refuses the file.
Tests include workbooks saved by LibreOffice and by openpyxl (`src/test/resources/imports`);
none saved by Excel itself has been tried.

Differences from the running system. These come from reading its code (`import/parser.ts`,
`import/zip.ts`, `import/service.ts`), not from running the two side by side:

| Case | Running system | This backend |
|---|---|---|
| XLSX library | ExcelJS | None: `XlsxArchive` and `XlsxSheet` |
| XLSX with more than 13 columns (the template has 15) | Refused by its archive check | Up to all 18 columns |
| XLSX carrying printer settings (`xl/printerSettings/*.bin`) | Refused | Accepted, never read |
| XLSX with a chart | Refused (formula references in the chart's XML) | Accepted; formulas are refused in the worksheet |
| XML part written as UTF-16 | Passes its text scan | Refused |
| Cell with part of its text in another font | Refuses the file | Read as its pieces joined |
| CSV lines of only commas; spreadsheet rows that are empty or only formatted | Error rows, counted toward the limit | Skipped, like empty lines |
| `row` in the answer | Position among the lines read | The line's number in the file |
| CSV line with more or fewer cells than the header | `CSV structure is invalid` for the file | `COLUMN_COUNT` for that row |
| Empty `allowed_units` cell | Row error | Keeps the stored choice, like every other empty cell |
| `field` of a wrong package choice | `allowedUnits.0` | `allowedUnits` |
| Problems listed for a row that breaks several rules | What its schema library reports | Every rule on its own; the list can differ, a valid row is valid in both |
| Stored review that is not a list of valid rows | Unhandled | `400 INVALID_IMPORT` |
| A product with one of the new SKUs created while the import is written | Unhandled | `409 IMPORT_CONFLICT` |
| What the two-at-once limit covers | The whole review | Decoding and reading the file |
| `IMPORT_LIMIT` | In its code, unreachable | Not present |

Reviews are stored in the running system's shape, so during the migration either system can
apply what the other reviewed (`CatalogImportApiIT.appliesAReviewTheSystemBeingReplacedStored`
uses rows as that system writes them; the reverse direction is not tested).

## Sign-in: shared with the running system

Both systems use the same `users`, `auth_sessions` and `auth_rate_limit_buckets` tables and the same
cookie, so a customer signed in through one is signed in through the other, and attempts are limited
across both. What makes that work, and must not change before cut-over:

- the session token is 32 random bytes as 43 URL-safe characters; only its SHA-256 is stored;
- the cookie is `__Host-obo_session` (HttpOnly, Secure, SameSite=Lax, Path=/);
- a session ends 8 hours after sign-in, after 30 idle minutes, when revoked, and when the account is
  disabled or its credentials change. The two times are the running system's defaults; where it
  is given others (`SESSION_TTL_SECONDS`, `SESSION_IDLE_SECONDS`), give this backend the same
  (`OBO_SESSION_TTL_SECONDS`, `OBO_SESSION_IDLE_SECONDS`), or the two judge one session differently;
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
| Client address behind the proxy | Trusted proxy ranges from its configuration | Tomcat's defaults (private ranges) via `server.forward-headers-strategy` |
| A session's "last used" time (`auth_sessions.last_seen_at`) | Written by every request that carries the session | Written at most once per thirtieth of the idle timeout (a minute), see below |

**When a session is marked as used.** The mark is a write made under the account's row lock. The
running system makes it for every authenticated request, and this backend did too. A page that sends
several requests together (the list of personal prices reads up to twenty products at once) then
has each request change the session's row while the others' transactions are locking the same row
under snapshot isolation; PostgreSQL refuses those with `40001` and they start over. Nothing failed,
but most requests of such a page ran more than once.

Now a request leaves the mark alone while the last one is younger than a thirtieth of the idle
timeout (`AuthSettings.usedMarkInterval`, one minute by default): `AuthService.authenticate` asks
without any lock, and `SessionRepository.touch` asks again under the lock, so that of requests which
arrive together only the first writes. The price is precision: `last_seen_at` can be up to a minute
behind the last request, so an unused session ends between 29 and 30 minutes after it, by this
backend's rule and by the running system's (which reads the same column). The idle timeout itself,
the 8 hours and everything that ends a session at once are unchanged.

Measured on the packaged application against a local PostgreSQL, one administrator's session,
`GET /api/admin/products/{id}`, ten rounds each, the second run on a warmed-up process (two cores,
client on the same machine; one run of each, so read the times as an order of size):

| Requests at once | Before: median, refused-and-rerun transactions | After |
|---|---|---|
| 20 | 75 ms, 141 per 200 requests | 37 ms, 0 |
| 40 | 126 ms, 245 per 400 requests | 56 ms, 0 |

The first twenty requests after the minute has passed (the session's mark made 70 seconds older by
SQL, ten rounds): all 200 answered `200`, the mark written in every round, no transaction refused.
Every request got `200` before the change as well.

Each kind of user reads their own account at their own address (`/api/account/profile`,
`/api/employee/profile`, `/api/admin/profile`); a session of another role gets `403`.

### Accounts, as the administrator manages them

`/api/admin/accounts` lists customers and employees (filters, search, paging) and creates an
account; `/{id}` lets an account in or keeps it out; `/{id}/wholesale` grants or withdraws wholesale
prices; `/{id}/reset-password` hands out a new temporary password. What holds for all of them:

- The administrator's own account is never listed and cannot be changed here (`404`).
- Each change is one transaction that first locks the administrator's session, then the account it
  changes, and writes a line to `audit_log` in the administrator's name.
- A temporary password is 32 random bytes, returned once and stored only as a hash; its owner must
  replace it at the next sign-in. It is hashed before the transaction starts, under the same
  concurrency budget as sign-in, so a burst of creations answers `429` instead of exhausting memory.
- Disabling, enabling and resetting advance the credential version, which ends every session of the
  account. Granting wholesale prices does not: the customer stays signed in.
- A wholesale decision carries what the administrator saw (`expectedApproved`); if that is no longer
  true the answer is `409 ACCOUNT_STALE`.
- A customer created here starts with wholesale prices; one who registers alone starts without.

### Staff roles and permissions

An employee may do nothing by default. The administrator defines roles (a name and a set of the
sixteen permissions in `identity/domain/staff/Permission`), gives them to employees, and may do
everything without holding one.

| Address | For | Does |
|---|---|---|
| `GET /api/admin/access` | administrator, employee | What the caller may do right now |
| `GET /api/admin/customer-lookup` | administrator, employee with `customers.lookup` | Customers who can sign in, by name |
| `GET`, `POST /api/admin/roles`, `PATCH /api/admin/roles/{id}` | administrator | Roles |
| `GET`, `POST /api/admin/employees` | administrator | Employees with the roles they hold; create one |
| `PATCH …/employees/{id}/profile`, `PUT …/roles`, `PATCH …/enabled`, `POST …/reset-password` | administrator | Change one employee |
| `GET /api/admin/access-history/{id}` | administrator | The record of changes to one employee or role |

What holds for all of them:

- **One lock orders everything.** Every staff operation starts by taking PostgreSQL advisory lock
  `4274260001` — shared for an operation, exclusive for a change to roles or employees — and only
  then locks the session. No operation runs on permissions that are being changed. The number is
  the same as in the system being replaced, so the two wait for each other while they run side by
  side. Other modules enter through `StaffAccessService.requirePermission` as the first step of
  their own transaction.
- **Changes are reviewed.** Every change carries a `reason` and `confirmed: true`, names the
  `expectedVersion` it was decided on (`409 RBAC_STALE` otherwise) and is written to `audit_log`
  with the state before and after. Passwords and their hashes are never written there.
- **A change to what someone may do signs them out.** Changing a role ends the sessions of everyone
  who holds it; so do new roles, a new login, enabling, disabling and a password reset. A new
  display name alone does not.
- **Serializable, retried.** Each operation is one serializable transaction, tried up to five
  times. If every attempt collides the answer is `409 RBAC_STALE` and the client reads again.
  Measured on one session: 0 of 120 reads with 3 requests in parallel, 3 of 120 with 8.
- These endpoints word their `INVALID_REQUEST` as "The employee access request is invalid" and
  their `NOT_FOUND` as "The employee or role was not found", as the system being replaced does.

Known difference: `page` and `limit` must be plain digits here; the system being replaced also
accepts other ways of writing a number (`1e2`, ` 5`).

### A customer's profile, as the administrator corrects it

`GET` and `PATCH /api/admin/customers/{customerId}/profile`, at the running system's address and
with its bodies. `customerId` is the profile's id (what orders and personal prices refer to), not
the account's. The profile is the name the shop knows the customer by and the phone number they
sign in with; a change names the `expectedVersion` it was decided on and carries a `reason` and
`confirmed: true`.

What is kept from the running system:

- **A new phone number is a new credential.** It advances the account's credential version, which
  ends every session of the customer; they sign in with the new number from then on. A new name
  alone leaves them signed in. Orders already placed keep the contact they were placed with.
- **Locks and their order.** Inside the transaction the administrator's own session is checked
  again under lock, then the customer's account row is locked, then the profile row: the order
  sign-in and every other change to an account take (`CustomerProfileLockIT` shows it with a
  second connection).
- **Serializable, retried.** Reading and changing are each one serializable transaction, tried up
  to five times. If every attempt collides the answer is `409 CUSTOMER_PROFILE_STALE` ("Refresh
  the customer profile before saving"), the same code as for a profile that has changed since the
  version named.
- **The checks, in this order:** `404 NOT_FOUND`; `409 CUSTOMER_PROFILE_STALE`;
  `409 CUSTOMER_PROFILE_UNCHANGED` when the name and the number are what is stored already,
  however the number is written; `409 CUSTOMER_PROFILE_LIMIT` and `CUSTOMER_CREDENTIAL_LIMIT` when
  a version is at the end of its 32 bits. A number another account has: `409 ACCOUNT_CONFLICT`.
  What is no Uzbekistan phone number: `400 INVALID_PHONE`, before the transaction starts.
- **The request.** Exactly five fields. Name, number and reason are measured without the space
  around them (as JavaScript trims: no-break spaces and the byte-order mark count as space, the
  control characters U+001C to U+001F do not) and may hold no control character; 160, 64 and 2000
  characters at most. No query string. 8 KiB at most.
- **Audit.** One line per change: action `CUSTOMER_PROFILE_UPDATED`, entity type `Customer`, the
  profile's id, the reason, `before` and `after` with `displayName`, `phone` and `version`, and in
  `after` also `phoneChanged` and `sessionsRevoked`.
- These endpoints word their `INVALID_REQUEST` as "The customer profile request is invalid" and
  their `NOT_FOUND` as "The customer profile was not found".

Tried on the packaged application over HTTP, against a throwaway database: six changes of
one profile on the same version at once gave one `200` and five `409 CUSTOMER_PROFILE_STALE`; six
customers given the same free phone number at once gave one `200` and five `409 ACCOUNT_CONFLICT`,
and one account had the number afterwards; a refused number left the profile, the audit log and
the customer's session as they were.

Known differences:

| Case | Running system | This backend |
|---|---|---|
| A body that is no JSON object (`[]`, `null`, a text) | `INVALID_REQUEST`, "The customer profile request is invalid" | `INVALID_REQUEST`, "The request is invalid", as for every endpoint here: such a body is refused before the handler sees it |
| A profile whose account is not a customer's | Looked for, answered `404` | Not looked for: the database lets no other account have a profile (`customers_user_id_role_fkey`) |

## Checkout: what is ported and what is not

The running system has two modes. Production runs with its newer mode switched off
(`v5Enabled: false`, `inventoryEnabled: false`), so this backend implements the mode production
uses: guests may check out, stock variants are not sold (a cart line that names one is answered as
unavailable), and a customer's fulfillment details are taken as sent.

Module rule in practice: `ordering` prices carts only through `catalog.application.CartPricing` and
reads who is signed in only through `identity.application`.

### Placing an order

`POST /api/orders` turns a stored quote into an order, in one serializable transaction that is
retried up to five times (then `409 ORDER_BUSY`). What it guarantees:

- **One answer per attempt.** The browser sends a `requestKey` (a UUID) with each attempt. The answer
  is remembered in `idempotency_records` under the buyer and that key, in the same transaction as
  the order; a repeat gets the same answer with `200`. The same key with another quote is
  `409 IDEMPOTENCY_CONFLICT`.
- **One order per quote.** A quote that already became an order is `409 QUOTE_USED`; after fifteen
  minutes it is `409 QUOTE_EXPIRED`.
- **Only its buyer.** A quote can be submitted by the guest context, or the customer account,
  session and password version, it was made for; for anyone else it does not exist (`404`).
- **Exactly what was shown.** The cart is priced again at submit. If the result differs in any
  field from the stored quote (a price, a product taken off sale, lost wholesale approval), nothing
  is ordered and a fresh quote is returned (`outcome: REQUOTE`).
- **Written once.** The order, its first revision, its lines (with the product's SKU, names,
  packaging and prices at that moment), the `ORDER_CREATED` event and the notification for the shop
  are inserted together; the database's own triggers check their totals at commit.

A guest gets a `publicToken` with the order and can look it up again with
`POST /api/orders/public`. The token is derived (HMAC-SHA-256 keyed with the guest's checkout
context token, over the request key and order id), so a retry can be given it again; only its
SHA-256 is stored.

**Payment step.** When the shop's payment QR is on, a signed-in customer pays first: submitting
writes a `payment_checkouts` row instead of an order and answers `outcome: PAYMENT`. The payment QR
counts as on only when it is enabled *and* the stored image's SHA-256 equals
`OBO_PAYMENT_QR_APPROVED_SHA256`, so replacing the image cannot put an unapproved QR in front of
customers. The setting is one row of `payment_qr_configuration` that the migrations insert. A
database without that row is damaged, not "payment off": wherever the setting is read (the
availability answer, submitting an order as a customer, the payment step, an order's payment QR)
the answer is `404 PAYMENT_QR_UNAVAILABLE`, as in the running system, and no order is made
without the payment step. With `OBO_PAYMENT_QR_APPROVED_SHA256` empty the setting is not read.

A customer's payment step lives under `/api/account/payment-checkouts` (customers only,
`@RequireCustomer`):

| Request | Answer |
|---|---|
| `GET` | The open step's id, if any, and whether a new checkout would go through the payment step |
| `GET /{id}` | The step: number to pay under, status (`PENDING`, `EXPIRED` after a day, `FINALIZED`), the confirmed quote, and the QR image's details while it can be shown |
| `GET /{id}/image/{assetId}`, `.../download/{assetId}` | The QR as a PNG, inline or as an attachment |
| `POST /{id}/finalize` | Creates the order from the confirmed quote, with the step's id and number; repeating it returns the same order |

The order is made from the quote stored with the step, not from today's prices: the customer has
already paid that amount. The QR image is served only for a pending step, only while it is still
the shop's active payment QR, and only after the file read from `OBO_MEDIA_LOCAL_ROOT` has been
checked against the size and SHA-256 recorded at upload (`503 PAYMENT_QR_INTEGRITY` otherwise).
`GET /api/payment-qr/availability` tells anyone whether customers currently pay by QR.

Image storage: the running system can also keep images in S3-compatible storage; production uses
a local directory, and only that is implemented here (`media.infrastructure.LocalImageStore`).

### Request size

Every request body is limited to 16 KB unless the handler says otherwise with `@MaxBody`
(`common.web`): 64 KB for a quote, 1 KB for submitting and for the guest look-up. A larger body is
refused with `413 REQUEST_TOO_LARGE` before it is interpreted, also when it does not declare its
length.

### A customer's orders

`/api/account/orders` (customers only) lists the customer's orders newest first, 24 a page
(`page`, `limit` up to 100), including orders staff placed for them. `/{id}` shows one order as it
was agreed: the product names, packaging and prices recorded on its lines, never today's catalog.
An order staff corrected shows the lines of its current revision. `/{orderId}/payment-qr` says
whether the order can be paid by the payment QR right now (`available`, or the `reason` it cannot)
for an order the customer placed themselves that is not cancelled, with the image under
`.../payment-qr/image/{assetId}` and `.../download/{assetId}`.

The `page` and `limit` parameters are read by `common.web.PageParams` for every list endpoint.

### Orders, as the staff handle them

Seven endpoints at the running system's addresses, with its bodies, answers and error codes
(read from `orders/operations.ts`, `orders/correction-catalog.ts`, `http/order-routes.ts`,
`auth/permissions.ts` and the shared `order-operations.ts`):

| Endpoint | Who | What it does |
|---|---|---|
| `GET /api/admin/overview` | administrator | How many orders wait at each step, how many customers owe, what approved customers owe |
| `GET /api/admin/orders` | administrator, employee who may see orders | The orders: `status`, `customerId`, `from`, `to`, `search`, `sort`, `page`, `limit` |
| `GET /api/admin/orders/{id}` | the same | One order: lines of the current revision, every revision, every event |
| `GET /api/admin/orders/{id}/print` | the same | The same order for its packing sheet; `409 ORDER_NOT_CONFIRMED` while it is new or once cancelled |
| `POST /api/admin/orders/{id}/transitions` | administrator | `{expectedVersion, status, reason?}`: the next status, or `CANCELLED` |
| `POST /api/admin/orders/{id}/corrections` | administrator | `{expectedVersion, reason, items}`: how many of each line are ordered and gathered, and where from; a line with quantity 0 is taken out |
| `GET /api/admin/orders/{id}/correction-products` | administrator | The products a new line could be chosen from; always `409 STOCK_COMMITTED_CORRECTION` (see below) |

Kept from the running system:

- An employee sees orders with `orders.read.all`, or only the ones they placed with
  `orders.read.own`; an order they may not see is answered `404`, like one that does not exist.
  Only the administrator is told what was paid (`settlementMode`, `paidUzs`, `remainingUzs`);
  an order paid more than it costs is answered `500 FINANCE_INTEGRITY` instead of being shown.
- The steps: `NEW` → `CONFIRMED` → `PREPARING` → `READY` → `COMPLETED`, through `DELIVERING`
  when a driver delivers; `CANCELLED` from any open status, always with a reason (1 to 2000
  characters, no control characters). Checked in this order: permission for the wanted status
  (`orders.issue`, `orders.pick` or `orders.update`), the order exists and may be seen, only the
  administrator moves these orders (`403`), `STOCK_ACTIVATION_REQUIRED` for an order of the stock
  workflow, `ORDER_STALE`, `ORDER_TERMINAL`, `ORDER_LIMIT`, `INVALID_TRANSITION`,
  `ORDER_NOT_PREPARED` (ready needs every line fully gathered, with its source).
- A change takes the order's row lock inside a serializable transaction, raises `version` by one
  and writes one `order_events` row (`ORDER_STATUS_CHANGED`, `{fromVersion, toVersion}`) and one
  `audit_log` row. Nobody is notified: the running system sends nothing on a status change either.
- Every refused request is `400 INVALID_REQUEST` "The checkout request is invalid"; a busy order
  is `409 ORDER_BUSY`.
- A correction names every line the order has, once (`ORDER_ITEMS_CHANGED` otherwise), each with
  `position`, `quantity`, `fulfilledQuantity` (no more than the quantity) and `fulfillmentSource`
  (`STORE`, `WAREHOUSE` or `BOTH`; required once anything is gathered), and always gives a
  reason. Checked in this order: the employee's roles allow gathering (`orders.pick`), the order
  exists and may be seen, `ORDER_STALE`, `ORDER_TERMINAL`, `ORDER_LIMIT` (the last version or the
  last revision number), new lines, a restated line, only the administrator corrects (`403`),
  `STOCK_ACTIVATION_REQUIRED` for an order of the stock workflow, `ORDER_ITEMS_CHANGED`,
  `ORDER_UNCHANGED`, `EMPTY_ORDER` (no line left; cancel instead), `MONEY_OVERFLOW` (`400`), and
  `ORDER_NOT_PREPARED` when an order that is `READY` or `DELIVERING` would keep a line not fully
  gathered. The body may be up to 32 KiB.
- A correction writes the order's next revision: one `order_revisions` row with who and why, the
  lines that stay copied from the current revision with what each was sold as and at what price,
  the order's `current_revision`, `total_uzs` and `version`, one `order_events` row
  (`ORDER_CORRECTED`, `{fromVersion, toVersion, fromRevision, beforeTotalUzs, totalUzs}`) and one
  `audit_log` row. Earlier revisions are never touched; the database checks, when the change is
  kept, that the revision comes to the sum of its lines. Nobody is notified.
- What the stock workflow alone allows is refused the way the running system refuses it while
  that workflow is off, which is how production runs: `operationId` or `additions` (new lines)
  with `409 STOCK_COMMITTED_CORRECTION`; `unitPriceUzs`, `unit` or `variantId` on a line with
  `400 INVALID_REQUEST` "Legacy correction requests cannot supply snapshot prices, units or
  variants"; and `correction-products` with `409 STOCK_COMMITTED_CORRECTION` for every order
  that exists. An employee is refused (`403`) whatever their roles allow: the running system
  lets an employee correct only confirmed orders of the stock workflow.
- A correction does not look at what was paid for the order, as in the running system: an order
  corrected to less than was paid for it is then answered `500 FINANCE_INTEGRITY` by the list.
  A settlement is only taken for a completed order and a completed order is corrected no more; a
  payment of a debt counts only towards such an order and up to what is unpaid of it; and a
  correction of a payment never leaves its order paid for more than it costs. So this cannot
  arise from money recorded here. It can for a payment kept from before these records for an
  order that is still open, as in the running system: the order corrected to less than that
  payment counts as.

Differences, and what follows from them:

- `allocations` in the body of a transition is refused as an unknown field. The running system
  reads it only for orders of the stock workflow, which production has switched off and which
  this backend does not move at all.
- A correction that carries an `operationId` is not looked up among the requests already
  answered. The running system keeps such a receipt only for a correction that added lines,
  which needs the stock workflow; with it off there is nothing a repeat could find, and the
  request is refused with `STOCK_COMMITTED_CORRECTION` either way.

Not built yet: sales at the counter (`/api/admin/seller/*`) and returns.

### Money: settlements and what customers owe

Contract: [`api/openapi/payment.yaml`](../api/openapi/payment.yaml). Everything is under
`/api/admin/finance` and for the administrator alone (`403 FORBIDDEN` for an employee whatever
their roles allow, as in the running system). Amounts are whole soums as decimal strings.

| Method and address | What it does |
|---|---|
| `GET /api/admin/finance/customers` | Customers by name with what each owes; `page`, `limit` (24, at most 100), `search` (part of a name in any letter case, or of a phone number; up to 160 characters) |
| `GET /api/admin/finance/customers/{id}` | One customer's account: the balance and a page of its movements, each with the balance after it; `page`, `limit`, `from`, `to` |
| `GET /api/admin/finance/customers/{id}/payments` | The customer's payments, oldest first, each with its corrections |
| `GET /api/admin/finance/orders/{id}` | What an order costs, what was paid, what remains, how it was recorded and its payments |
| `POST /api/admin/finance/orders/{id}/settlement` | Records a completed order as paid for |
| `POST /api/admin/finance/customers/{id}/opening` | Records what a customer owed before these records began; once per customer |
| `POST /api/admin/finance/customers/{id}/payments` | Records a payment of what a customer owes, towards one of their recorded orders or none |
| `POST /api/admin/finance/customers/{id}/adjustments` | Raises or lowers what a customer owes, for a reason |
| `POST /api/admin/finance/payments/{id}/corrections` | Records what a payment really was: its amount, how and when it was received |
| `GET /api/admin/finance/operations/{id}` | What an operation recorded; `404` when nothing was |

Kept from the running system:

- Creating an order or completing it records no money. The settlement does, once, for an order
  that is `COMPLETED`: `FULL` (what was received is the total), `PARTIAL` (more than nothing,
  less than the total; the rest is charged to the customer) or `CREDIT` (nothing received, all
  of it charged). Anything received carries a `method` (`CASH`, `CARD`, `TRANSFER`) and the time
  it was received, kept to the millisecond and no later than a minute from now; nothing received
  carries neither. A guest's order can only be `FULL`.
- The body is exactly `operationId`, `confirmed: true`, `expectedVersion`, `expectedRevision`,
  `mode`, `paidUzs`, `method`, `receivedAt`. Every malformed request is `400 INVALID_REQUEST`
  "The financial request is invalid".
- Checked in this order: the order exists (`404`); the customer's account can still be changed
  (`FINANCE_LIMIT`); the order can (`ORDER_LIMIT`); it has the version and the revision the
  decision was made on (`ORDER_STALE`); it is completed (`ORDER_NOT_COMPLETED`; an order of the
  stock workflow would need `ISSUED`); it is not recorded yet (`ORDER_SETTLED`); no payment or
  movement is kept for it from before (`FINANCE_LEGACY_REVIEW`); the amount fits the mode
  (`INVALID_SETTLEMENT`); a guest owes nothing (`GUEST_DEBT_FORBIDDEN`); the customer's balance
  is sound (`500 FINANCE_INTEGRITY` when below nothing) and stays within what can be kept
  (`400 MONEY_OVERFLOW`); the money was not received in the future (`INVALID_PAYMENT_TIME`).
- One settlement writes, in one serializable transaction: an `order_payments` row when anything
  was received, a `customer_ledger` row of kind `CHARGE` when anything is owed, one
  `order_settlements` row, the order's next `version`, the customer's next `finance_version` and
  one `audit_log` row (`ORDER_SETTLED`, with the operation's id as the request id). None of these
  rows can be changed or removed afterwards; the database checks, as each is written, that the
  settlement agrees with its mode, its payment and its charge.
- A recording is idempotent per `operationId` and administrator. The same id with the same
  instructions is answered with what was recorded the first time and records nothing more; with
  other instructions it is `409 IDEMPOTENCY_CONFLICT`. What is compared is the SHA-256 of the
  instructions written the way the running system writes them (`{id, input, kind}` with the keys
  in order), kept in `idempotency_records` under the scope `p7:finance:<administrator>` for
  36 500 days, so an operation recorded by either system is recognised by the other. A request
  that could not be fitted in between others is `409 FINANCE_BUSY`: send the same operation again.
- The balance after a movement is counted over the whole account, whatever page or period is
  asked for. A payment counts as its newest correction says (`effectiveAmountUzs`).
- The four recordings about a customer's debt carry `operationId`, `confirmed: true` and
  `expectedVersion`: the `finance_version` of the customer's account the decision was made on
  (`409 FINANCE_STALE` "The customer balance changed; refresh before recording" when it is
  another, said before `FINANCE_LIMIT`). A `reason` is 1 to 2000 characters once the space
  around it is gone, with no control characters. Each writes its rows, the account's next
  version and one `audit_log` row in one serializable transaction, and is idempotent the same
  way as a settlement (kinds `OPENING`, `PAYMENT`, `ADJUSTMENT`, `PAYMENT_CORRECTION`).
- A debt from before (`amountUzs` above nothing, `reason`): refused with `409 OPENING_EXISTS`
  once one is kept; then the balance must be sound and stay within what can be kept. Writes a
  ledger row of kind `OPENING`; audit `FINANCE_OPENING`.
- An adjustment (`amountUzs` above or below nothing, never `0`; `reason`): `409 OVERPAYMENT`
  "This operation would create an unsupported negative customer balance" when the customer would
  owe less than nothing, `400 MONEY_OVERFLOW` when more than can be kept. Writes a ledger row of
  kind `ADJUSTMENT`; audit `FINANCE_ADJUSTMENT`.
- A payment of a debt (`amountUzs` above nothing, `method`, `receivedAt`, and optionally
  `reason` and `orderId`; neither may be `null`). Checked in this order: the account; no more
  than is owed (`OVERPAYMENT`); with an order: it exists (`404`), can still be changed
  (`ORDER_LIMIT`), is this customer's, recorded as paid for and completed
  (`409 PAYMENT_ORDER_INVALID`), and the amount is no more than is unpaid of it as its payments
  now count (`OVERPAYMENT` "This amount exceeds the unallocated order debt"); then the time
  (`INVALID_PAYMENT_TIME`). Writes an `order_payments` row (the reason as its `note`), a ledger
  row of kind `PAYMENT` below nothing, and the order's next version when one is named; audit
  `FINANCE_PAYMENT`.
- A correction of a payment (`expectedCorrectionRevision`, `amountUzs` that may be `0`,
  `method`, `receivedAt`, `reason`). The payment row is never changed: a `payment_corrections`
  row with the next revision says what it counts as. Checked in this order: the payment exists;
  for a customer's payment the account (`expectedVersion` is its version); the order, when there
  is one (`ORDER_LIMIT`); for a guest's payment `expectedVersion` is the order's version
  (`FINANCE_STALE` "The payment history changed; refresh before correcting"); the newest
  correction is the one named, `0` for none (`FINANCE_STALE` "The payment has already been
  corrected"); the time; a guest's payment keeps its amount
  (`409 GUEST_PAYMENT_CORRECTION_UNSUPPORTED`); something differs from what the payment counts as
  now, to the millisecond (`409 PAYMENT_UNCHANGED`); the order is not paid for more than it
  costs (`OVERPAYMENT`); the customer's balance. When the amount differs the customer's debt
  moves by the difference with a ledger row of kind `ADJUSTMENT` naming the order, tied to the
  correction. The account and the order get their next versions even when only the method or
  the time differs; audit `FINANCE_PAYMENT_CORRECTED` on the payment.

Differences, and what follows from them:

- An `operationId` (and every other id) is read in any letter case and kept in lower case. The
  running system keys an operation on the text as it was sent, so there the same id in another
  case is a second operation, which the unique key on the payment then refuses.
- A customer whose balance is below nothing makes the list of customers answer
  `500 FINANCE_INTEGRITY`, as that customer's own account does. The running system fails its own
  check of the answer there and says only `500`.
- A `reason` holding half of a character pair (a lone surrogate) is `400 INVALID_REQUEST`. The
  running system takes it and then fails in the database, which cannot keep it.

Not built yet (stage C3 and later): the customer's own view of what they owe, and the upload
and activation of the payment QR by the administrator.
