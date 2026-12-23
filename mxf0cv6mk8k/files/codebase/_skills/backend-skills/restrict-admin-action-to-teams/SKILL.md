---
name: restrict-admin-action-to-teams
description: >
  Restrict a Faire Admin action to a specific set of admin Teams using capabilities, rolled out as a
  3-PR stack (grant, enforce, revoke) so no legitimate user loses access mid-rollout. Use
  when asked to "restrict an admin action/endpoint to a team", "lock down an admin page/button",
  "make X Risk-only / CX-only", or "gate an admin endpoint behind a capability".
paths:
  - core/core-capabilities/**
  - "**/capability_enum.proto"
  - "**/*Api.kt"
  - "**/*ApiV?.kt"
  - "**/*Action.kt"
  - "**/*Rpc.kt"
metadata:
  id: b1ba54d0-ee23-4574-88f0-9b49d7e3f271
  version: 2
  product_area: CAPABILITIES
---

# Restrict an Admin Action to Specific Teams

Goal: gate an existing Faire Admin action behind a capability held only by designated
`AdminTeamConfiguration` teams, with a minimal PR stack and **no rollout window where a legitimate
user loses access**.

Related skills: `capabilities-review` (reviews these PRs — its framework reference explains
enforcement semantics), `endpoints-backend` (creating new endpoints), `gh-stack`
(stacking mechanics).

## Inputs — ask the user if missing

1. **The action**: what does the user do in Faire Admin (page + button/flow)?
2. **Target teams**: which admin Teams should keep access?

Do **not** decide reuse-vs-new capability yet — that decision needs the endpoint audit below.

## Step 1 — Map the action to endpoints (frontend repo)

- Find the page/component in `frontend/packages/admin/` (or in the `Faire/frontend` repo) for implementing the action.
- Trace the network calls it makes (via the generated `web-api` clients) and list every endpoint.
- Separate **mutating** endpoints (the action itself) from **read** endpoints (page data). Default
  scope is the mutating endpoint(s); restricting reads can blank out pages for other admins —
  confirm read-endpoint scope with the user.

## Step 2 — Audit current enforcement (backend repo)

For each in-scope endpoint, record:

- `@RequiredCapabilities` on the function.
- `@UserSession(allowedRoles = [...])` — roles like `MAKER`/`RETAILER` indicate a dual-use endpoint.
- Inline `capabilitiesClient.hasCapabilities*` calls in the code path — these gate access exactly
  like the annotation; auditing annotations alone misses them.
- **Which internal teams currently have access** — derivable entirely from config, since internal
  users get UserRoles exclusively through Team assignments:

  - teams holding each existing capability: `grep -r "CapabilityEnum.X" core/core-capabilities/`
  - for role-gated endpoints: teams whose `userRoles` list includes one of the endpoint's
    `allowedRoles` (grep the `*TeamConfiguration.kt` files for `UserRole.X`).

  This list is the ground truth for which teams need temporary grants in PR 1.

## Step 3 — Choose the capability

In order of preference:

1. **Reuse an existing capability** only when both hold:

   - the action is thematically part of what the capability already gates, **and**
   - the teams holding it match (or can be narrowed to) the target teams.

   Before reusing, enumerate **every** endpoint that capability gates
   (`grep -r "CapabilityEnum.X" --include="*.kt"` for annotations and `hasCapabilities` calls):
   granting it to a new team grants all of those endpoints; narrowing its holders restricts all of
   them. If that blast radius is wrong, do not reuse.

2. **Mint a new internal-only capability** when the action must be independently
   grantable/revocable. Add to
   `protos/protos-capabilities/src/main/proto/faire/capabilities/capability_enum.proto` with
   `productArea`, `title`, `description`, and `(internalOnly) = true`. Name it after the action
   (e.g. `UPDATE_BANK_TRANSFER_SETTINGS` for the "Enroll bank transfer" action).

Search the proto by keyword before minting — near-duplicate capabilities are permanent
admin-surface clutter. But do not over-reuse either: if the action needs a different audience than
the capability's other endpoints, a new capability is correct.

## Step 4 — Endpoint disposition

- **Dual-use (`@UserSession` roles include Brand/Retailer)** → Default: create a new admin-only
  endpoint (`endpoints-backend` skill) gated by the chosen capability and point the admin frontend
  at it. Note: an `internalOnly` capability on the shared endpoint would restrict only internal
  users (external users fall back to role checks), so the split is for clarity/safety rather than
  strictly required — flag the trade-off to the user.
- **Already gated by a capability** → If that capability passed the Step 3 reuse test, keep it and
  narrow team grants only. Otherwise add a new capability on the endpoint (replacing or alongside
  the old one — confirm which with the user, since `@RequiredCapabilities` requires **all** listed).
- **Role-only (no capability)** → Add the chosen capability via `@RequiredCapabilities`.

## Step 5 — The 3-PR stack

Never combine grant + enforce in one PR — the sessions service (reads `TeamConfiguration`) and the
endpoint's service deploy independently, so same-PR changes cause 403s during the deploy gap
(`capabilities-review` flags this as a deployment timing risk). For the same reason, land the stack
one PR at a time in the rollout order below, never from the top PR: landing PR 2 or PR 3 also lands
every PR below it in the same batch.

**PR 1 — capability + grants** (deploys with sessions):

- Add the new capability to the proto (if minting).
- Grant to the target teams in **all envs**.
- Grant **temporarily, prod-only**, to `ADMIN_ADMINISTRATOR` plus every other prod team that
  currently has access (the Step 2 audit list).
- Do **not** grant to the staging Administrator team — that is what lets you verify the 403 in
  staging before touching prod.

**PR 2 — enforce**: add `@RequiredCapabilities` to the endpoint(s) (or add the new admin-only
endpoint). No team-configuration changes in this PR.

**PR 3 — revoke temporary grants**: remove the prod-only grants from Administrator/other internal
teams. No new grants here — everything the target teams need was granted in PR 1.

## PR descriptions and deployment order

Each PR description must state: the capability, the endpoints being restricted, the teams that will
hold access afterwards, and the rollout order below. A per-env end-state table makes the intent
unambiguous:

| Env      | Administrator   | Target teams |
| -------- | --------------- | ------------ |
| prod     | ❌ (after PR 3) | ✅           |
| non-prod | ❌ (after PR 2) | ✅           |

Rollout order:

1. Merge PR 1; wait for the **sessions** service to deploy (grants live, nothing enforced yet).
2. Merge PR 2; wait for the endpoint-owning service(s) to deploy (enforcement live; temporary prod
   grants keep current users working).
3. Verify in staging/prerelease: a target-team member succeeds; a staging Administrator gets 403.
4. Merge PR 3; sessions deploys (temporary prod grants removed — access is now target-teams-only).

## Checklist before merging PR 3

- Staging/prerelease verification (deployment-order step 3) is complete.
- The grants being removed are not required by any _other_ endpoint the temporary teams still need
  (only relevant when a reused capability gates multiple endpoints).
- `capabilities-review` findings on all three PRs are addressed.
