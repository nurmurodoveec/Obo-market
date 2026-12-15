# 4. Sessions stay compatible with the running system

Date: 2026-12-15 · Status: accepted

## Context
During the migration some paths are served by the running system and some by this backend, for the
same browser. A customer must not have to sign in twice, a sign-out must end the session everywhere,
and password-guessing limits must count attempts against both systems together.

The running system keeps opaque session tokens in an HttpOnly cookie, stores their SHA-256 in
`auth_sessions` with a per-session CSRF token, hashes passwords with Argon2id, and counts attempts in
`auth_rate_limit_buckets`. Database triggers already enforce part of this (sessions are revoked when
credentials change; a session row can only be "seen later" or "revoked").

## Decision
The `identity` module reads and writes those tables in exactly the same format and applies exactly the
same rules: token and cookie format, lifetimes, lock order (account row, then session row), attempt
limits, Argon2id parameters, the order of request checks, and the error codes. Its tests create rows
the way the running system does and verify password hashes that system produced.

The web side is one small interceptor (`SessionInterceptor`) and one annotation (`@RequireSession`)
rather than Spring Security's filter chain. Every rule above is specific to the shared tables, so the
framework's own session, CSRF and login machinery would have to be switched off or overridden piece by
piece, and each override would be a place where the two systems could silently drift apart. Only
Bouncy Castle is used, for Argon2id.

## Consequences
The two systems share sessions for as long as both run. The format cannot be changed until cut-over.
Authorisation today is "signed in" and "has role"; staff permissions arrive with the roles part of this
module. This decision is to be revisited at cut-over, when compatibility no longer constrains the
design: moving the same rules behind Spring Security then is a contained change, because controllers
depend only on `@RequireSession` and `AuthenticatedSession`.
