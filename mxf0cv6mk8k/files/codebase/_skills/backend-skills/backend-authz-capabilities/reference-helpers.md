# Reference: Faire function-level authz primitives

Deep reference for `backend-authz-capabilities`. The `SKILL.md` is the quick guidance; this file gives
exact symbols, definition sites, and behavior. **Line numbers drift — re-confirm at use time.**

## Annotations & enforcement

`@UserSession` annotations are enforced by `UserSessionAuthorizationInterceptor`
(`misk-core/.../authentication/UserSessionAuthorizationInterceptor.kt`) **before** the handler runs, so an
inner method check can be laxer than the annotation and must not be relied on for fine-grained gating. The
interceptor is created off `@UserSession`; `@RequiredCapabilities` is read alongside it — so a capability
gate only takes effect when `@UserSession` is also present. The enforcement order is:

- If `@RequiredCapabilities` is present and the caller has a session, the **capability is checked first**:
  - caller is in the capabilities framework (an employee) but lacks it → `forbidden()` (**403**);
  - caller is _not_ in the framework (`NO_ACCESS_TO_CAPABILITIES`) → fall back to the role check;
  - granted → allow.
- The role check (`shouldAllowAccessByUserRole`) gates non-framework callers; failure → `unauthorized()`
  (**401**). So role + capability is **not** an AND — capability gates employees, `allowedRoles` gates
  everyone else. Declare both for a staff endpoint so non-employees still 401.

**Caveat — `@RequiredCapabilities` is not always _truly_ required:** for external (brand/retailer) users,
"restricted" capabilities (`ACCOUNT_USER_RESTRICTED_CAPABILITIES`) are dropped from the required set, and
the check falls back to roles if the capabilities RPC fails — so don't treat the annotation as a hard
guarantee. (Faire is actively tightening this; see the access-control direction docs.)

`@UserSession` params (`core/core-session/core-session-api/.../UserSession.kt`): `allowedRoles`;
`allowPublic` (anyone, incl. unauthenticated — most permissive); `allowAnyRole` (any authenticated user);
`allowsWhileImpersonating`, `useRobotSession`, `optional`. `UserRole.ALL` in `allowedRoles` admits any
authenticated caller — and unauthenticated ones on the legacy monolith filter path (the misk interceptor
401s a session-less caller unless `optional = true` with no required capabilities). Treat it as the legacy
`allowPublic`; either way it's over-broad on a privileged action — prefer `allowPublic`/`allowAnyRole`.

`@RequiredCapabilities([CapabilityEnum.X])` — `core/core-capabilities/.../RequiredCapabilities.kt`.

`@BackendAccess` (`misk-core/misk-core-api/.../BackendAccess.kt`) — **a real, enforced Misk service-account
gate**: `InternalServiceAuthModule.kt` binds `AccessAnnotationEntry<BackendAccess>(services = ["backend",
"backend-worker"])`, so only those service accounts may call. It restricts the _caller service_, **not** the
end user — it does no role/capability check and trusts the calling service to have authorized the user.
`@Authenticated(services=[...])` / `@AnyServiceAccess` are the related Misk service-account gates.

## CapabilitiesClient (programmatic checks)

`core/core-capabilities/core-capabilities-api/.../CapabilitiesClient.kt` (abstract; prod impls include
`LocalCapabilitiesClient` and an RPC-backed client). Authorization failures throw `ForbiddenException`
(**403**, `core/core-endpoints/.../ApiException.kt`).

- `hasCapabilities(userToken, accountUserToken, capabilitiesRequired, …): CapabilityResponse` — no throw.
- `hasCapabilitiesOrThrow(userToken, accountUserToken, capabilitiesRequired)` — throws on missing.
- `hasCapabilitiesOrOneOfUserRolesOrThrow(userToken, accountUserToken, roles, capabilitiesRequired,
userRolesRequired)` — **the idiomatic mixed check**; throws `ForbiddenException` (and if `userToken` is
  null). Reference call-site: `UserApi.impersonate` (`backend-users/.../UserApi.kt`).
- `isFaireWorker(sessionData): Boolean` — true if the user has `DEFAULT_EMPLOYEE` or an employee role
  (no throw; for defense-in-depth checks). Note: an `ADMIN` not in the capabilities framework can pass a
  capability gate via the role fallback — capability gates are authoritative for framework users, not a
  hard block on everyone.

`CapabilityEnum` — `protos/protos-capabilities/.../capability_enum.proto` (hundreds of values, e.g.
`DEFAULT_EMPLOYEE`, `ADMIN_EDIT_BRANDS`, `MANAGE_PAYMENT`, `GENERAL_USER`). Capabilities are granted via
**Teams** (`TeamEnum`) associated with `UserRole`s; a user's granted capabilities ride in the session.

## Grant / role / team assignment (the self-grant surface)

- Role patch: `AdminUserApi.createUser` / `patchUser` (`backend-users/.../AdminUserApi.kt`) — target from
  path/body, **caller** privilege verified in `RealAdminUserService.canCurrentUserManageRoles(...)`: a
  non-ADMIN caller must hold `MANAGE_USER` (itself a `UserRole`, not a capability) **and** already hold
  the roles being assigned; an `ADMIN` may
  assign non-ADMIN roles, but assigning `ADMIN` itself requires `MANAGE_USER`. Mirror this — gate the grant
  and never let a caller assign privilege they aren't authorized for.
- Team (capability) assignment: `TeamManagementApi.setUserTeams` (`/api/admin/team/user`). There is **no**
  standalone `grantCapability` endpoint — capabilities flow through team membership, so the self-grant
  signal to watch is `setUserTeams` / role assignment, not a `grantCapability` call.

## Impersonation / act-as

- `UserApi.impersonate` (`/api/user/impersonate`) — `@UserSession([ADMIN, CUSTOMER_SUPPORT])` +
  `@RequiredCapabilities([DEFAULT_EMPLOYEE])`; verifies the caller via
  `hasCapabilitiesOrOneOfUserRolesOrThrow`, blocks impersonating guests/admins/service accounts, and
  audit-logs to **`DbImpersonationLog`** (immutable).
- Edit-as-brand: `RealUserSessionManager.editAsBrand`; the caller check
  (`user.isAdmin() || user.isCustomerSupport() || user.isMakerEditor()`) and the no-nesting guard live in
  `validateUserAuthorizeForEditAsBrand`.

## Anti-pattern shapes (illustrative)

Generic code shapes for the review anti-patterns — illustrative, not real call sites; confirm the real
guard before flagging a specific endpoint.

```kotlin
// over_broad_auth — a privileged action open to any caller
@UserSession(allowedRoles = [UserRole.ALL])  // ❌ (or allowPublic/allowAnyRole) on a staff/state-changing action
fun forceCompletePayment(@PathParam("token") t: Token<PAYMENT>) { … }
// Fix: @UserSession(allowedRoles = [UserRole.ADMIN]) + @RequiredCapabilities([CapabilityEnum.MANAGE_PAYMENT])

// privilege_from_request — the privilege decision reads the request, not the principal
val isAdmin = request.isAdmin                // ❌ attacker controls request.isAdmin
if (isAdmin) deleteAnyUser(request.userToken)
// Fix: if (sessionData.isAdmin) { … }       // ✅ from the authenticated principal

// self_grant_confused_deputy — assignment with no actor-privilege check
fun setUserTeams(req: SetUserTeamsRequest) { // ❌ any caller can assign any team/roles to anyone
    teamService.setTeams(req.userToken, req.teamIds)
}
// Fix: verify the caller may manage the target privilege (canCurrentUserManageRoles) + a capability gate

// service_gate_without_user_authz — @BackendAccess gates the SERVICE, not the user
@BackendAccess                               // ✅ restricts caller to backend/backend-worker — but NO user check
fun adminRecalculatePayouts(req: Request) { … }  // ❌ acts on a user action, user's privilege unverified
// Fix: add @UserSession + caps, or verify the forwarded user was authorized upstream
```

## Test helpers (capability/role negative test)

Build a user with a role via `sessionDataProvider.setRetailerUser()` / `setAdminUser()` /
`setRolelessUser()`, grant capabilities via `capabilitiesClient.setUserCapabilities(userToken,
setOf(CapabilityEnum.X))`. For an endpoint test invoked over HTTP, assert on the response status — missing
capability → **403**, missing role → **401** (as `UserSessionAuthorizationInterceptorTest` does). For a test
that calls a throwing method directly, use the `com.faire.api.*` throwable assertions
(`assertThatThrownBy { … }.isForbidden()` / `.isUnauthorized()`).
