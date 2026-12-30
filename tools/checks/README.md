# Checks against a running application

The unit and integration tests (`./mvnw verify`, `npm test`) run in the build. The scripts here
check what those cannot: the real frontend in a real browser against the real backend and a
real PostgreSQL, the API over real HTTP with several requests at the same moment, and how every
staff screen fits at every width.

They are working tools, written while the screens were built: dense, one check per line. They
are kept because each one has caught something the tests did not.

**They write to the database they are pointed at.** Use them only on a local, throwaway one.

## What is here

| Script | What it does | Checks |
|---|---|---|
| `seed.py` | Puts the accounts the checks work with into a local database. Safe to run again | — |
| `workspace_flow.py` | The staff workspace in Chromium at phone and desktop width: sections, products, categories, accounts, employees, roles, appearance, signing out | 48 |
| `import_flow.py` | Importing products from CSV and XLSX files: refusals, review, saving, a file reviewed before the catalog changed | 23 |
| `personal_prices_flow.py` | The prices agreed with one customer: adding, changing, withdrawing, conflicts made behind the page by SQL | 28 |
| `customer_profile_flow.py` | A customer's profile: a new name, a new phone number (the customer's session ends), refusals, the record of changes | 22 |
| `staff_orders_flow.py` | Orders in the workspace: the list and its overview, one order step by step, the packing sheet as it prints, a change made behind the page, cancelling with a reason, what an employee is shown | 27 |
| `staff_order_corrections_flow.py` | Correcting an order through its page: fewer of a line, a line taken out, lines gathered, an order taken from new to completed, a correction made behind the page, what an employee is shown | 25 |
| `finance_flow.py` | Recording money through an order's page: a part payment asked about and confirmed, the debt followed to the customer's account and the list of customers, on credit, a guest's order, a settlement made behind the page, what an employee is shown | 33 |
| `finance_debt_flow.py` | Recording what a customer owes through the account's page: a debt from before, an adjustment, a payment towards an order, a correction of a payment and its history, a recording decided on an older account, a guest's payment corrected on the order's page | 34 |
| `layout_sweep.py` | 54 screens × 8 widths × 4 language-and-theme pairs: sideways scrolling, parts past the edge, touch targets under 44 px, clipped text, page errors | 1728 screens |
| `personal_prices_smoke.py` | The personal-price endpoints over HTTP, with simultaneous requests | — |
| `priced_catalog_flow.py` | The shop's product and catalog pages for a guest, for the customer a personal price was agreed with, and after signing out: the prices shown and the address they are read from | 9 |
| `priced_catalog_smoke.py` | The catalog at the viewer's prices over HTTP: a personal price reaches that customer's catalog and cart and nobody else's; reads around a change of the price; an ended session | — |
| `customer_profile_smoke.py` | The customer-profile endpoints over HTTP, with simultaneous requests | — |
| `staff_orders_smoke.py` | The staff order endpoints over HTTP as the administrator and three employees, with simultaneous changes of one order | — |
| `staff_order_corrections_smoke.py` | The correction endpoints over HTTP: refusals, revisions, an order taken from new to completed, simultaneous corrections, a correction against a confirmation, employees (39 checks) | — |
| `finance_smoke.py` | The finance endpoints over HTTP: refusals, an order paid in part, on credit and in full, a guest's order, the same operation again and many times at once, many operations for one order at once, the reads, employees (45 checks) | — |
| `finance_debt_smoke.py` | The four recordings about a customer's debt over HTTP: refusals, a debt from before, adjustments, payments of a debt towards an order and towards none, corrections of payments and of a guest's payment, the same operation again and many times at once, many payments and many corrections at once (64 checks) | — |
| `session_mark_measure.py` | Measures many requests of one session at once: time, refusals, transactions the database made start over | — |
| `lib.py` | Settings, the database, an API client, signing in, making a customer who is signed in, placing an order as a guest or as that customer, taking an order to completed, making an employee, the tally of checks | — |
| `import-files/` | The files `import_flow.py` and `layout_sweep.py` upload | — |

Of the customer's side of the shop only the prices on the product and catalog pages have a script
(`priced_catalog_flow.py`); `lib.place_order` places an order over the API the way a guest's
browser does. The cart, checkout, orders and payment screens were checked the same way when they
were built, with scripts that were not kept; write new ones before changing those screens.

## Running them

```bash
docker compose up -d db                              # PostgreSQL on localhost:5432, database obo
cd backend && OBO_DB_PASSWORD=obo ./mvnw spring-boot:run -Dspring-boot.run.profiles=local
cd frontend && npm ci && npm run dev                 # http://localhost:5173

pip install playwright openpyxl && playwright install chromium   # once; psql must be on PATH
python3 tools/checks/seed.py                         # once per database
python3 tools/checks/workspace_flow.py               # and so on; exit code 0 when all pass
python3 tools/checks/layout_sweep.py 390-ru          # one width and language; no argument: all
```

Start the backend on an **empty** database: the `local` profile creates the schema and loads the
sample catalog (13 products, 5 categories) the checks expect. `seed.py` adds the administrator
`local-owner` (with the backend test fixture's password, read from `IdentityFixture.java`), two
customers at retail prices, an employee and three roles.

Settings are environment variables with the defaults above; see the top of `lib.py`. Set
`OBO_CHECK_LOG` to the backend's log file to have the smokes also check that nothing was logged
as an error.

## What to know before relying on them

- **Do not edit `frontend/src` while a browser check runs.** The dev server reloads the page and
  the check fails for no reason of its own.
- The flows read the Uzbek (Latin) texts of the interface. A changed text breaks the check that
  looks for it; change both.
- Each script removes what it made, in a `finally`. One exception: an account that has signed in
  is named in the audit log, which is append-only, and cannot be removed.
  `customer_profile_smoke.py` leaves one such customer per run.
- Orders cannot be removed either: their lines and events are append-only. `staff_orders_smoke.py`
  leaves four orders, three employees and three roles per run, `staff_orders_flow.py` three orders,
  an employee and a role, `staff_order_corrections_smoke.py` three orders, two employees and two
  roles, `staff_order_corrections_flow.py` two orders, an employee and a role, and `layout_sweep.py` two orders the first time it runs on a database.
- `layout_sweep.py` puts two personal prices on the sample customer while it runs and takes them
  away at the end; if it is killed they stay until the next run.
- Timing numbers from `session_mark_measure.py` depend on the machine and on how warm the JVM is:
  run it twice and read the second run.
- All of this was run with Chromium only, on Linux and once on Windows 11 against the Docker
  stack. Safari, Firefox and real phones were never tried.
- On Windows: clone with LF endings (the repository's `.gitattributes` sees to it), use `python`
  for `python3`, and put a `psql` on `PATH`; one that runs `docker exec <db container> psql` does.
