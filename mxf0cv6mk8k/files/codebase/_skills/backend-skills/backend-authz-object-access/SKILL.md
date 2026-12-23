---
name: backend-authz-object-access
description: >
  Faire's pattern for object-level authorization / tenant-scoped access (IDOR / BOLA prevention). Use
  when planning, writing, or reviewing an endpoint, action, service, or query that loads, mutates, or
  returns a tenant-owned object (order, cart, product, invoice, image, conversation, …) identified by a
  caller-supplied token. Covers deriving the owner from the session, scoped loads, the ownership-helper
  catalog, guest-token HMAC, and the cross-tenant negative test.
paths:
  - "**/src/main/kotlin/**/*Api.kt"
  - "**/src/main/kotlin/**/*ApiV*.kt"
  - "**/src/main/kotlin/**/*Action.kt"
metadata:
  id: b7224bbb-cdc3-44dd-a8e1-e6e2e60774ab
  version: 4
  product_area: SECURITY
file_review_triggers:
  - "**/*Api.kt"
  - "**/*ApiV*.kt"
  - "**/*Action.kt"
  - "**/*Service.kt"
  - "**/*Queries.kt"
content_review_triggers:
  - "findByToken|findByTokenOrNull|findByTokens|findMutableByToken"
  - "@PathParam|@QueryParam"
  - "validateHmacTokenIfRequired|hmacToken"
---

# Object-level authorization & tenant scoping (IDOR / BOLA)

Most Faire HackerOne reports are broken object-level access control: an endpoint takes a caller-supplied
token (`brand_order_token`, `product_token`, `invoice_token`, …), loads the object by that token alone,
and acts on it — without checking the caller owns it. The route is authenticated and role-gated, so it
looks safe; the missing check is object-level.

This is the source of truth for object-level (horizontal) authorization; it deepens the IDOR rules in
`endpoints-backend`. Out of scope: vertical privilege escalation (`@RequiredCapabilities`, `allowAnyRole`,
self-grant) — that's the sibling `backend-authz-capabilities` skill; and the right object returned with
fields the caller may not see (e.g. another party's payment instrument nested in a `BrandOrder` / `User` /
`Payment`) — that's the sibling `backend-authz-response-data` skill. For a deep exploit-narrative audit,
escalate to a dedicated security review.

## When to use

Any change where a handler/service/query resolves a **caller-supplied token/ID** to a tenant-owned
object and reads, returns, or mutates it. Signals: a `*Api`/`*Action` method with a `@PathParam`/body
token; a `findByToken(...)` / `findMutableByToken(...)` call; or a list/search/index query with no tenant
predicate. A role/capability gate does **not** make this inapplicable — it gates _who calls the route_,
never _which object they touch_. Out of scope: `findByToken` in a job/consumer/internal service with no
session principal — there is no caller to scope to.

## Secure pattern

The invariant: **the principal comes from the session, never the request.** Reconcile every object
access against a session-derived owner. AAA order (`styleguide/codeorganization.md`): validate
permissions first, then input (see `endpoint-input-validation`), then delegate. Three correct shapes,
preferred first:

1. **Scoped load** — fetch already filtered by the caller's tenant, so a foreign token returns nothing.
   Canonical: `CartAuthChecker.assertCartAccess(cartToken)` (scoped internally via the retailer-keyed
   `loadCart`); products: `ProductQueries.findByTokensForBrand(session, tokens, brandToken)` — never bare
   `findByTokens`.
2. **Load then compare** — load by token, then assert ownership before use, via a catalog helper.
3. **Guest / public** — when identity can't come from the session, validate an unforgeable token
   (`validateHmacTokenIfRequired`) before use.

```kotlin
// owner from session; a foreign token resolves to nothing
val retailerToken = sessionDataProvider.getOrThrow().retailerToken ?: throw forbidden()
return orderService.findByRetailer(retailerToken)   // scoped to the caller's tenant
```

Prefer **structural** scoping — per-access-pattern query classes or a validated-identifier (RAIV) type —
over a per-endpoint owner check; details + the per-object helper catalog (cart, order, shipping, product,
messenger, invoice, image, session) are in **[reference-helpers.md](reference-helpers.md)**. Don't
hand-roll the comparison.
When authoring or fixing a check, prefer the narrowest ownership helper that matches the endpoint:
`checkUserOfBrand` / `checkUserOfRetailer` for owner-only access, not deprecated employee-or-user helpers
as a quick fix. Use boolean helpers such as `isUserOf` only when their result is explicitly consumed and
fails closed. Use employee/admin access only when explicitly required, and gate it with explicit
capabilities per `backend-authz-capabilities`.
Fail closed — prefer `notFound()` (404; no existence oracle) or `forbidden()` (403). 401 is for a
missing/invalid credential, not an owner mismatch, so don't reach for it in new checks. (Some existing
scoped checkers do raise 401 — `CartAuthChecker` — or 400 — `ConversationAccessChecker`; recognize those
as valid, don't flag them.)

## Planning checklist (Plan Mode)

When a plan adds/changes an object-accessing endpoint, answer per endpoint — don't defer to authoring:

- Which objects does it touch by caller-supplied token, and who owns each (brand / retailer / user)?
- Can the owner come from the session? If yes, use it and drop the request's owner token. If it must be
  in the request, it's an **admin** endpoint (separate class, `/api/<svc>/admin/*`, admin caps) or a
  **guest** endpoint (HMAC-validated) — not a customer endpoint.
- Which scoped loader / catalog helper applies, and what's the fail-closed response (prefer 404)?
- A **cross-tenant negative test** is an acceptance criterion (see below).

## Anti-patterns

Review surface. **Decision rule:** on the path that uses a caller-supplied token, flag if **none** of
these appears — a session-derived owner check that fails closed (`checkUserOf*`,
`requireAuth(isUserOf(...))`, `if (!isUserOf(...)) throw ...`, `requireAuth(loaded.owner == session)`), a
tenant-scoped finder (`*ForBrand` / `assertCartAccess` / a catalog helper), or (guest)
`validateHmacTokenIfRequired`. A bare boolean owner-helper call whose result is ignored is not a check.
A present-but-deprecated check
(`checkEmployeeOrUserOf`) counts as an existing owner check in review, but don't introduce it while
authoring or fixing unless employee access is intentional and separately capability-gated. Quote the
changed line + a one-sentence abuse case; severity per the table below. If the real problem is
_above-privilege_ (an over-broad role/capability gate or a self-grant) rather than _wrong-object_, defer to
`backend-authz-capabilities` — flag it under one skill, not both.

- **no_ownership_checker** — an object identified by a caller-supplied token is read, returned, or passed
  to a write/sink with no ownership check (whether or not a `findByToken` is visible in the diff).
  _Fix:_ scoped load or a catalog helper before use.
- **no_tenant_predicate** — a query (including a list/search/index query, not just a token-batch finder)
  filters by id but not tenant; e.g. `findByTokens` where `findByTokensForBrand` exists. _Fix:_
  tenant-scoped finder, or add the tenant predicate.
- **trusts_client_supplied_owner_id** — owner/tenant token taken from the request and acted on without
  comparing to the session. _Fix:_ derive from session, or compare (`isUserOf`) and fail closed.
- **missing_loaded_object_owner_comparison** — the request token is checked, but a _different_ loaded
  object's owner is never compared. _Fix:_ assert `loaded.ownerToken == sessionToken` after the load.
- **owner_resolution_returns_caller_own_tenant** — an owner resolver returns the _caller's_ tenant
  (stub/TODO), so the check always passes. _Fix:_ resolve the object's real owner from its record.
- **null_owner_passthrough** — the ownership check allows when the resolved owner is null — e.g. a boolean
  checker like `isImageOwnedByBrand` that returns `true` for a null/absent owner (and bypasses Faire
  workers). A present boolean owner-check is **not** automatically a safe write gate. _Fix:_ resolve the
  true owner and fail closed on a write when ownership is unresolved.
- **no_hmac_or_owned_token** — guest/`allowPublic` endpoint derives identity from the looked-up object
  with no HMAC. _Fix:_ `validateHmacTokenIfRequired` / an owned token.
- **guards_inside_role_branch** — checks live inside `if (isBrand)` / `if (isRetailer)`, leaving the
  fall-through path unguarded. _Fix:_ check on every path; deny the neither-tenant case.
- **capability_or_role_gate_mistaken_for_ownership** — `@UserSession` / `@RequiredCapabilities` present,
  no per-object check. _Fix:_ add an object-level check even when the route is role-gated. (Exception: a
  dedicated admin endpoint — admin-only caps, separate `/api/<svc>/admin/*` class — may legitimately take
  an owner token in the path; that's the intended pattern, not a finding.)
- **dual_use_admin_customer_endpoint** — one endpoint serves admin **and** customer callers (`allowedRoles`
  lists a customer role + `UserRole.ADMIN`, with `isAdmin` branching), or a public/customer endpoint returns
  admin-only or unpublished (draft/deleted) objects/fields. _Fix:_ split into a customer endpoint and a
  separate `/api/<svc>/admin/*` admin class, each with its own request/response DTO and access-scoped
  queries.

## Severity & review output

Deterministic mapping:

| Finding                                                                            | Severity                  |
| ---------------------------------------------------------------------------------- | ------------------------- |
| Cross-tenant **write**/state-change, or **read** of PII / financial / customs data | **Blocking**              |
| Internal/employee-only gap, or reachability unconfirmable from the diff            | **Verify** (non-blocking) |
| Defense-in-depth only                                                              | **Low**                   |

**no-finding is valid** — don't invent IDOR on a diff with no token-keyed object access. End a
multi-finding review with counts + the `skills_referenced: [backend-authz-object-access]` footer.

## Cross-tenant negative test

**Authoring:** a change isn't done without a test proving a non-owner is denied — create two tenants, have
A call with B's token, assert denial with `isNotFound()` / `isForbidden()` (`ApiExceptionTestUtils`; use
`isUnauthorized()` only when the helper under test raises 401, e.g. `CartAuthChecker`),
in `src/integrationTest`. `BrandApiReviewTest` is the two-tenant reference shape.

**Review:** flag a new owner-scoped endpoint that adds no such negative test — an observation on the diff,
not a test the reviewer writes or runs.
