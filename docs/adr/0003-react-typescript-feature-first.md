# 3. React and TypeScript, organised by feature

Date: 2026-12-15 · Status: accepted

## Context
The first-generation frontend already used React and TypeScript, but as very long lines, hand-written
routing and many global style sheets, which made it hard to continue.

## Decision
Keep React and TypeScript — the stack most engineers already know — and rebuild with standard tools:
React Router, TanStack Query, Zod, CSS Modules, Vitest, ESLint, Prettier. Code is grouped by business
feature, not by file type.

## Consequences
New engineers recognise every tool. The approved "B — Nur" design is carried over as design tokens.
