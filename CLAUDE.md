# Obo Platform — notes for an AI agent working in this repository

Read [docs/HANDOFF.md](docs/HANDOFF.md) first: it says what exists, how work is checked here,
what was never verified, and the owner's rules. Then `README.md`, `docs/ARCHITECTURE.md`,
`docs/MIGRATION_PLAN.md`, `docs/CONTRIBUTING.md` and `backend/README.md`.

The rules that matter most:

- This is the rebuild (Java 21 / Spring Boot, React / TypeScript). The running system at
  https://obo.markets is a different code base (`obo-markets`); it is read as the reference and
  never changed.
- Never deploy, never write to a production database, never print or commit a secret, never
  force push. Ask the owner before any of the first two, every time.
- Agree with the owner on what to build before building it. Commits, pushes, pull requests and
  merges in this repository need no further permission.
- Port behaviour from the running system's code, read, not from memory. Say what differs.
- A piece is done when its tests, mutation checks (`tools/mutation`), real-HTTP or browser checks
  (`tools/checks`) and documents are done, and the pull request says what was checked and what
  was not. Do not write a number that was not measured.
- Answer the owner in clear Uzbek (Latin). Everything in the repository is in English.

Commands:

```bash
cd backend && ./mvnw verify                       # needs PostgreSQL: OBO_TEST_DB_URL, OBO_TEST_DB_USER
cd frontend && npm ci && npm run lint && npm run typecheck && npm test && npm run build
python3 tools/checks/seed.py && python3 tools/checks/workspace_flow.py   # see tools/checks/README.md
```
