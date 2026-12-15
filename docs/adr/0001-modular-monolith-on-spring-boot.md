# 1. Modular monolith on Java 21 and Spring Boot

Date: 2026-12-15 · Status: accepted

## Context
The first-generation backend is Node.js (Fastify, Prisma). The owner wants a backend that large teams in
Uzbekistan can staff and maintain for years. The domain needs strong transactions across orders, stock
and payments, and there is one small team and one database.

## Decision
Rebuild the backend as one Spring Boot application on Java 21, organised as modules with enforced
boundaries (`api` / `application` / `domain` / `infrastructure`). Keep PostgreSQL and the existing schema.

## Consequences
One deployable, simple operations, real transactions. Module rules must be checked automatically
(ArchUnit), because nothing physical stops a shortcut. A module can be split out later if it ever needs to be.
