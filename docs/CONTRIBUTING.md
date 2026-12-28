# Contributing

## Branches

- `main` is always releasable. Changes reach it through pull requests that pass CI. Until GitHub
  Actions can start its jobs again (see [HANDOFF.md](HANDOFF.md)), "pass CI" means the same
  commands run by hand, with their results in the pull request.
- Work happens on short-lived branches: `feature/<module>-<what>`, `fix/<what>`, `chore/<what>`.
- One pull request does one thing and is small enough to review in one sitting.

## Commits

[Conventional Commits](https://www.conventionalcommits.org): `feat(catalog): add price quote endpoint`.
Types: `feat`, `fix`, `refactor`, `test`, `docs`, `chore`, `build`, `ci`. The body says *why*.

## Definition of done

- Code is formatted, lints clean and type-checks (`npm run lint`, `npm run typecheck`; `./mvnw verify`).
- New behaviour has tests; a bug fix has a test that failed before the fix.
- The OpenAPI contract and the frontend Zod schema change together with the endpoint.
- Every user-facing text exists in all four languages.
- No secrets, tokens or production data in the repository.

## Code style

**Java** — google-java-format. Records for DTOs and value objects. Constructor injection only.
No business logic in controllers or entities' setters. Package-private by default.

**TypeScript** — Prettier, ESLint, `strict`. Named exports. One component per file.
Lines stay under 100 characters. No `any`. Money is `bigint`, never `number`.

**CSS** — CSS Modules, design tokens only, mobile first. Touch targets at least 44 px.

## Decisions

Significant decisions are recorded in `docs/adr`. Add a new record instead of rewriting an old one.
