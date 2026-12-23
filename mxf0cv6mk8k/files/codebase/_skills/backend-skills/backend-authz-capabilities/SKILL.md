---
name: backend-authz-capabilities
description: >
  Faire's pattern for function-level authorization — roles, capabilities, and privilege-escalation
  (BFLA) prevention. Use when planning, writing, or reviewing an endpoint, action, or service that
  performs a privileged or state-changing operation, gates on @UserSession / @RequiredCapabilities,
  grants or assigns a role/capability/team, or impersonates / acts-as another principal. Covers the
  narrowest role/capability gate, deriving privilege from the authenticated principal, confused-deputy /
  self-grant, and the capability negative test.
paths:
  - "**/src/main/kotlin/**/*Api.kt"
  - "**/src/main/kotlin/**/*ApiV*.kt"
  - "**/src/main/kotlin/**/*Action.kt"
  - "**/src/main/kotlin/**/*Capabilit*.kt"
  - "**/src/main/kotlin/**/*Role*.kt"
  - "**/src/main/kotlin/**/*Authoriz*.kt"
  - "**/src/main/kotlin/**/*Authenticat*.kt"
  - "**/src/main/kotlin/**/*Access.kt"
  - misk-core/misk-mcp/src/main/kotlin/**/*.kt
  - "**/src/main/kotlin/**/*Resource.kt"
  - "**/src/main/kotlin/**/*Admin*.kt"
metadata:
  id: 2b3b841c-9f26-4b2b-bcef-4638044ef08d
  version: 3
  product_area: SECURITY
file_review_triggers:
  - "**/*Api.kt"
  - "**/*ApiV*.kt"
  - "**/*Action.kt"
  - "**/*Resource.kt"
  - "**/*Service.kt"
  - "**/*Capabilit*.kt"
  - "**/*Role*.kt"
  - "**/*Admin*.kt"
content_review_triggers:
  - "@UserSession|@RequiredCapabilities|@Authenticated|@BackendAccess"
  - "allowPublic|allowAnyRole|UserRole\\.ALL|\\bisAdmin\\b|\\bhasCapabilit|CapabilityEnum"
  - "\\bset\\w*Team|\\bset\\w*Role|\\badd\\w*Role|\\bassign\\w*Role|\\bimpersonat|\\bactAs\\b|\\beditingAsBrand"
---

# Function-level authorization (roles, capabilities, privilege escalation)

The vertical counterpart to object-level access control: privilege escalation is a caller performing an
action **above their privilege**, or **granting themselves** privilege. Authentication passes; the gap is
the function-level gate — a missing, over-broad, or absent role/capability check, or a privilege/identity
decision taken from the request instead of the authenticated principal.

One skill, three surfaces: **Plan Mode** → `## Planning checklist`; **authoring** → `## Secure pattern`;
**PR review** → `## Anti-patterns`. This is the source of truth for function-level (vertical) authorization;
it deepens the auth/capability guidance in `endpoints-backend`. Object-level access (horizontal — reaching
the _wrong object_) is the sibling `backend-authz-object-access`; which fields a caller may receive (nested
payment / PII data in responses) is the sibling `backend-authz-response-data`; for a deep exploit-narrative
audit, escalate to a dedicated security review.

## When to use

A change to a privileged or state-changing endpoint/service that gates on `@UserSession` /
`@RequiredCapabilities` / `@BackendAccess`, uses `allowPublic` / `allowAnyRole` / `UserRole.ALL`, branches
on `isAdmin`/`hasCapability`, grants/assigns a role/capability/team, or impersonates / acts-as. Out of
scope: pure object-ownership (a caller reaching another tenant's object) — use `backend-authz-object-access`;
and enumerating the team-access impact of a capability/team-mapping change (which teams gain or lose which
endpoints) — that is `capabilities-review`'s job, don't duplicate its impact tables.

## Secure pattern

The invariant: **privilege and identity come from the authenticated principal, never the request.** Gates
run before the handler, so an inner check can be laxer — don't rely on the route gate alone for
fine-grained decisions.

1. **Narrowest gate.** Declare the narrowest `@UserSession(allowedRoles = [...])` and, for staff/admin
   actions, `@RequiredCapabilities([CapabilityEnum.X])`. The interceptor checks the capability first — a
   caller _in_ the capabilities framework (an employee) who lacks it gets **403** — and falls back to the
   role check for callers _not_ in the framework (**401**). So declare **both**: capability gates
   employees, `allowedRoles` gates everyone else. `allowPublic`/`UserRole.ALL` only for a genuinely public,
   self-validating endpoint (e.g. a signature-verified webhook). (Caveat: a capability gate isn't a hard
   guarantee for external users — see [reference-helpers.md](reference-helpers.md).)
2. **Dynamic check** — when the requirement depends on the request, check programmatically:
   `capabilitiesClient.hasCapabilitiesOrOneOfUserRolesOrThrow(sessionData.userToken, …, capabilitiesRequired,
userRolesRequired)` (throws `ForbiddenException`, 403).
3. **Grants / role / team assignment.** Gate the mutation on a capability **and** verify the _caller_ may
   manage the target privilege — a caller can't assign a role they aren't authorized for
   (`RealAdminUserService.canCurrentUserManageRoles`). Target from the path/body; the actor's privilege
   from the session.
4. **Impersonation / act-as.** Verify the caller's privilege, block sensitive targets (admins / service
   accounts), and audit-log (`DbImpersonationLog`).
5. **Internal RPCs.** `@BackendAccess` restricts the _calling service account_ (backend / backend-worker)
   but does **no** user-level role/capability check — it trusts the caller to have authorized the user. If
   the user's privilege matters, add `@UserSession` + caps too.
6. **Customer vs admin** are separate classes — admin under `/api/<svc>/admin/*` with admin roles + caps.

```kotlin
@POST @Path("/admin/refund/{payment_token}")
@UserSession(allowedRoles = [UserRole.ADMIN])           // gates non-framework callers (401)
@RequiredCapabilities([CapabilityEnum.MANAGE_PAYMENT])  // gates employees (403); checked first
fun adminRefund(@PathParam("payment_token") token: Token<PAYMENT>): Refund { ... }
```

Helper signatures, the grant/impersonation patterns, and status codes:
**[reference-helpers.md](reference-helpers.md)**. Don't decide privilege from a request field. Fail closed.

## Planning checklist (Plan Mode)

When a plan adds/changes a privileged endpoint, answer per endpoint:

- Is it privileged / state-changing? Declare the **narrowest** roles + `@RequiredCapabilities`.
- Does any role / `isAdmin` / capability / `userId` decision read from the request? Move it to the principal.
- Does it grant/assign privilege or impersonate? Verify the caller's privilege + audit-log, and ensure a
  caller can't grant above their own privilege.
- Internal-only? `@BackendAccess` gates the service account, not the user — add a user gate if user
  privilege matters; confirm the route isn't reachable from the external gateway unguarded.
- A **capability/role negative test** is an acceptance criterion (see below).

## Anti-patterns

Review surface — flag only on a **privileged / state-changing** path; quote the changed line + a
one-sentence escalation case; severity per the table below. If the issue is really a _wrong-object_
(horizontal) problem rather than an _above-privilege_ (vertical) one, defer to the sibling
`backend-authz-object-access` — flag it under one skill, not both. Illustrative code shapes per
anti-pattern: **[reference-helpers.md](reference-helpers.md)**.

**Default to no-finding.** Raise a privilege-escalation finding only when you can cite the exact changed
line and a specific gap — a role/capability gate that is missing, over-broad, or bypassable; a
privilege/identity decision taken from the request instead of the session; or an unguarded grant /
impersonation — and name the escalation it enables. If the required gate is present, privilege is derived
from the authenticated principal, or the check is delegated to an authorized service, state plainly that
it is correctly gated and stay silent. Over-flagging correctly-gated code erodes trust; optional hardening
ideas are **not** findings.

- **over_broad_auth** — `allowPublic` (allows unauthenticated), `UserRole.ALL` (any authenticated caller —
  and unauthenticated ones on the legacy monolith path), or `allowAnyRole` (any authenticated user) on a
  privileged or state-changing action. _Fix:_ narrow to the required roles/caps (the open form only for a
  truly public, self-validating endpoint).
- **missing_capability_gate** — a privileged (typically staff/employee) endpoint with no
  `@RequiredCapabilities` where structurally similar siblings have one. _Fix:_ add the narrowest capability.
- **privilege_from_request** — a role / `isAdmin` / capability / `userId` decision derived from the request
  body/header/param rather than the principal. _Fix:_ derive it from the authenticated session.
- **self_grant_confused_deputy** — a grant / role / team-assignment path that doesn't verify the _caller_
  may manage the target privilege, letting a user elevate themselves. _Fix:_ check the actor is authorized
  for the target role/capability (`canCurrentUserManageRoles`).
- **inner_check_laxer_than_route** — a route gate is present but the inner method check is laxer/absent;
  the route gate only gates entry. _Fix:_ enforce the real check in the service.
- **service_gate_without_user_authz** — an internal/admin RPC gated only by `@BackendAccess` (service
  account, no user-level check) that acts on a user-supplied action without the user's privilege verified.
  _Fix:_ add `@UserSession` + caps, or verify the forwarded user was authorized upstream.
- **unaudited_impersonation** — act-as / impersonation without verifying the caller's privilege, blocking
  sensitive targets, or audit-logging. _Fix:_ verify the caller, block admins/service accounts, log to
  `DbImpersonationLog`. **Not a finding** when all three are already present (caller privilege verified,
  sensitive targets blocked, `DbImpersonationLog` written) — that's the correct shape; don't flag it. In
  Faire, impersonation gated `@UserSession([ADMIN, CUSTOMER_SUPPORT])` + `@RequiredCapabilities([DEFAULT_EMPLOYEE])`
  (as `UserApi.impersonate` does) is the **accepted** gate — don't flag `DEFAULT_EMPLOYEE` as "too broad" or
  raise `missing_capability_gate` on it when those three controls are present.

## Severity & review output

Deterministic mapping:

| Finding                                                                                         | Severity                  |
| ----------------------------------------------------------------------------------------------- | ------------------------- |
| An ordinary caller can perform a staff/admin action, or grant themselves a role/capability      | **Blocking**              |
| Internal-role-only gap, or a check that may be enforced elsewhere / unconfirmable from the diff | **Verify** (non-blocking) |
| Defense-in-depth only                                                                           | **Low**                   |

**no-finding is valid.** End a multi-finding review with counts + the
`skills_referenced: [backend-authz-capabilities]` footer.

## Capability / role negative test

**Authoring:** prove an under-privileged caller is denied — build a caller **without** the required
capability/role → call → assert denial (403 for a missing capability, 401 for a missing role); add a
positive case. For an HTTP-invoked endpoint test, assert on the response status (as
`UserSessionAuthorizationInterceptorTest` does); for a test calling a throwing method directly, use the
`com.faire.api.*` throwable assertions (`assertThatThrownBy { … }.isForbidden()` / `.isUnauthorized()`).
Grant capabilities in tests via `capabilitiesClient.setUserCapabilities(...)`, in `src/integrationTest`.

**Review:** flag a new privileged endpoint that adds no such negative test — an observation on the diff,
not a test the reviewer writes or runs.
