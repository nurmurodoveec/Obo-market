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
| `layout_sweep.py` | 31 screens × 8 widths × 4 language-and-theme pairs: sideways scrolling, parts past the edge, touch targets under 44 px, clipped text, page errors | 992 screens |
| `personal_prices_smoke.py` | The personal-price endpoints over HTTP, with simultaneous requests | — |
| `priced_catalog_flow.py` | The shop's product and catalog pages for a guest, for the customer a personal price was agreed with, and after signing out: the prices shown and the address they are read from | 9 |
| `priced_catalog_smoke.py` | The catalog at the viewer's prices over HTTP: a personal price reaches that customer's catalog and cart and nobody else's; reads around a change of the price; an ended session | — |
| `customer_profile_smoke.py` | The customer-profile endpoints over HTTP, with simultaneous requests | — |
| `session_mark_measure.py` | Measures many requests of one session at once: time, refusals, transactions the database made start over | — |
| `lib.py` | Settings, the database, an API client, signing in, the tally of checks | — |
| `import-files/` | The files `import_flow.py` and `layout_sweep.py` upload | — |

Of the customer's side of the shop only the prices on the product and catalog pages have a script
(`priced_catalog_flow.py`). The cart, checkout, orders and payment screens were checked the same
way when they were built, with scripts that were not kept; write new ones before changing those
screens.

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
- `layout_sweep.py` puts two personal prices on the sample customer while it runs and takes them
  away at the end; if it is killed they stay until the next run.
- Timing numbers from `session_mark_measure.py` depend on the machine and on how warm the JVM is:
  run it twice and read the second run.
- All of this was run with Chromium only, on Linux and once on Windows 11 against the Docker
  stack. Safari, Firefox and real phones were never tried.
- On Windows: clone with LF endings (the repository's `.gitattributes` sees to it), use `python`
  for `python3`, and put a `psql` on `PATH`; one that runs `docker exec <db container> psql` does.
