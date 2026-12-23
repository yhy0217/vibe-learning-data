---
name: capabilities-review
description: >
  Review PRs that affect capability-based authorization. Always triggers when a PR adds, removes, or
  modifies @RequiredCapabilities annotations on any endpoint, changes capabilities assigned to any
  team in *TeamConfiguration.kt files (AdminTeamConfiguration, BrandTeamConfiguration,
  RetailerTeamConfiguration, ServiceAccountTeamConfiguration, TestingOrchestrationTeamConfiguration),
  or adds/removes capabilitiesClient.hasCapabilities / hasCapabilitiesOrThrow / hasCapabilitiesOrOneOfUserRolesOrThrow
  calls in production code. Posts a PR comment describing the exact access impact: which teams gain or
  lose endpoint access, which endpoints become accessible or restricted per team, and flags any
  unexpectedly sensitive grants.
metadata:
  id: 3f2a1b8c-9e4d-4f7a-b2c5-1a3d5e7f9b2c
  version: 4
  product_area: CAPABILITIES
file_review_triggers:
  - "**/capabilities/*TeamConfiguration.kt"
  - "**/*TeamConfiguration.kt"
content_review_triggers:
  - "@RequiredCapabilities"
  - "capabilitiesClient\\.hasCapabilities"
  - "capabilitiesClient\\.hasCapabilitiesOrThrow"
  - "capabilitiesClient\\.hasCapabilitiesOrOneOfUserRolesOrThrow"
  - "CapabilityEnum\\."
---

# Capabilities Review Skill

## Purpose

This skill posts a precise, factual comment on any PR that changes capability-based authorization.
Capability changes can silently expand or restrict access for entire classes of users (all brand admins,
all retailer buyers, all CX agents, etc.). The reviewer must enumerate the exact impact so the PR author
and security-aware reviewers can verify intent.

## Capabilities Framework — Embedded Reference

Use this embedded knowledge to avoid re-researching the framework on every review.

### Core model

- A **Capability** (a `CapabilityEnum` value) gates one or more API endpoints via `@RequiredCapabilities`.
- A **Team** is a named set of capabilities assigned to groups of users. A user has the **union** of
  capabilities across all Teams they belong to.
- Teams live in `*TeamConfiguration.kt` files:
  - `AdminTeamConfiguration` — Faire-internal employees, contractors, BPOs (internal-only users)
  - `BrandTeamConfiguration` — Brand (maker/MAKER) users
  - `RetailerTeamConfiguration` — Retailer (RETAILER/GUEST_RETAILER) users
  - `ServiceAccountTeamConfiguration` — Third-party service integrations (Decagon, AI Tools, etc.)
  - `TestingOrchestrationTeamConfiguration` — Test orchestration accounts only
- All team configs live in:
  `core/core-capabilities/core-capabilities-api/src/main/kotlin/com/faire/capabilities/`

### Endpoint enforcement

`@RequiredCapabilities([CapabilityEnum.X, CapabilityEnum.Y])` on an endpoint means a user needs
**all** of X and Y. The annotation can be on a function or a class.

When both `@UserSession(allowedRoles = [...])` and `@RequiredCapabilities([...])` are present:

- **Internal users** (Admin\*): capabilities always checked; UserRoles ignored. (A caller not in the
  capabilities framework — or a capabilities-RPC failure — falls back to the `UserSession` role check.)
- **External users** (Brand/Retailer): the required set is first reduced — capabilities listed in the
  `ACCOUNT_USER_RESTRICTED_CAPABILITIES` denylist setting (or the global `RESTRICTED_CAPABILITIES`), or
  marked `internalOnly = true`, are dropped. Whatever remains is checked like any capability
  (missing → 403). If nothing remains, the check falls back to the `UserSession` role check.
  (See `CommonCapabilityChecker.calculateRequiredCapabilities`.)

A capability marked `internalOnly = true` in its proto definition is silently dropped from the required
set for external (Brand/Retailer) users — assigning it to their team is a no-op, and it never gates them
(the endpoint falls back to its remaining capabilities/roles for those users).

### Access via `capabilitiesClient`

Inline checks using `capabilitiesClient.hasCapabilities(...)` in service/action code behave the same
as the annotation — the result is a boolean/response that code branches on. Adding such a check
restricts access; removing one widens access.

### What makes a capability sensitive

Use Faire's [Data Classification Framework](https://app.notion.com/p/faire/Faire-Data-Classification-Framework-3452efb5c25a81359b65e109d5739a0e)
as the lens for evaluating sensitivity. Flag a capability change as ⚠️ SENSITIVE when it involves
any of the following:

**🔴 Restricted-data exposure** — capabilities that grant access to data in the Restricted tier:

- Payment and financial account data: full payment instrument details, bank account/routing numbers,
  Faire Pay banking data, ACH details, credit limits, or the ability to initiate or modify charges
  and payouts
- Sensitive PII: government IDs, SSN, date of birth, biometrics, or background/credit check records
  for customers or employees
- Security credentials or security-critical infrastructure: API keys, session tokens, encryption
  keys, secret config vars, security logs, or administrative access to backing datastores
- Material Non-Public Information (MNPI): GMV, revenue, margin, cash burn, or other undisclosed
  financial metrics

**🟠 Confidential-data exposure to the wrong party** — capabilities that let one party see another
party's confidential data or let external (brand/retailer) users see internal Faire operational data:

- A brand capability that accesses another brand's orders, analytics, or financials
- A retailer capability that accesses another retailer's data
- An external-user capability that reads internal admin data (fraud reviews, salesforce data,
  credit reports, internal account flags)

**Admin-only operations that could cause system-wide harm:**

- Account impersonation or session delegation
- User/employee account management and deactivation
- Bulk account operations
- Platform configuration and settings changes
- Account or brand activation/deactivation
- Fraud and risk queue management
- Commission, order-minimum, or payment-plan overrides

When evaluating, look at what the **capability name describes** and what **endpoints it gates** to
judge whether it falls into one of these categories. Use your judgment — the goal is to surface
changes that a security-aware reviewer should pay extra attention to, not to enumerate every
possible capability name.

## Review procedure

### Step 1: Identify all capability-related changes in the diff

Scan the PR diff for each of the following change types. List every instance found before analyzing
impact.

**A. Endpoint-level changes** (`@RequiredCapabilities` added/removed/modified):

- For each modified endpoint, record: file path, HTTP method + path (from `@GET`/`@POST`/etc. + `@Path`
  annotations on the same function or class), and whether capabilities were **added** or **removed**.
- Note whether the endpoint also has `@UserSession` (affects whether external users are impacted).

**B. Team-level changes** (capabilities added/removed from a `*TeamConfiguration.kt` entry):

- For each modified team entry, record: the `TeamConfiguration` file, the team name (e.g.,
  `ADMIN_CX_INTERNAL`, `RETAILER_BUYER`), and which `CapabilityEnum` values were added or removed.

**C. Inline capabilitiesClient changes** (in service/action code):

- For each added or removed `capabilitiesClient.hasCapabilities*` call, record: file path, approximate
  line, which `CapabilityEnum` value(s) are checked, and whether the check was added (restricts) or
  removed (widens).

### Step 2: Determine access impact for endpoint changes

For each **capability added to an endpoint** (restricts who can call it, or adds a new requirement):

1. Grep `*TeamConfiguration.kt` files for that `CapabilityEnum` value to find which teams currently
   hold it. Command: `grep -r "CapabilityEnum.THE_CAPABILITY" core/core-capabilities/`
2. List those teams. These are the teams whose members **can now call** this endpoint (everyone else
   is blocked).
3. If the endpoint previously had no `@RequiredCapabilities` and is gaining one, note that all users
   who previously had access via `@UserSession` roles alone will now also need to be in one of those
   teams (for internal users) or have the capability rolled out (for external users).

For each **capability removed from an endpoint**:

1. Identify what capability is removed. Find which teams hold it (same grep).
2. Determine whether remaining capabilities on the endpoint still restrict access, or whether access
   is now fully open to role-bearing users.
3. Describe the net effect: who gains access (if the restriction is loosened) or whether the change
   is purely additive (more ways to qualify).

### Step 3: Determine access impact for team changes

For each **capability added to a team**:

1. Grep the codebase for endpoints using that capability:
   `grep -r "@RequiredCapabilities.*CapabilityEnum.THE_CAPABILITY" --include="*.kt" -l`
   and also `grep -r "hasCapabilities.*THE_CAPABILITY" --include="*.kt" -l`
2. List each affected endpoint (HTTP method + path). These are the endpoints that members of this
   team **now gain access to** (that they did not have before, assuming they weren't in another team
   with the capability).
3. Cross-check whether those endpoints are also guarded by other capabilities that the team does not
   have — if so, note the team still cannot fully reach those endpoints without the other capabilities
   too.

For each **capability removed from a team**:

1. Same grep to find affected endpoints.
2. List those endpoints. Members of this team **lose access** (unless they are in another team that
   retains the capability).
3. Note any other teams that still hold the capability so the reviewer can verify the intent
   (e.g., "ADMIN_CX_ADVANCED retains this capability, so advanced CX agents are unaffected").

### Step 4: Determine access impact for inline capabilitiesClient changes

For each **added inline check**:

- The code path is now restricted to users with that capability.
- Identify which teams have the capability and state that only those team members can now reach this
  code path.

For each **removed inline check**:

- The code path is now accessible to whoever can call the surrounding endpoint.
- State what was previously restricted and what audience can now reach it.

### Step 5: Flag sensitive capabilities and internalOnly mismatches

**Sensitive flagging:** Apply the criteria in the "What makes a capability sensitive" section above.
For any capability change that qualifies:

- Mark it with **⚠️ SENSITIVE** in the comment.
- Explain concisely why it is sensitive in terms of data classification or operational risk (e.g.,
  "grants access to raw payment instrument data — Restricted tier under Faire's Data Classification
  Framework", or "allows impersonating arbitrary user accounts").

**internalOnly mismatch:** When a capability is being added to a `BrandTeamConfiguration` or
`RetailerTeamConfiguration` entry, check whether that capability is marked `internalOnly = true` in
its proto definition. To check: find `capability_enum.proto` (under `protos-*/`) and look for the
entry matching the capability name; if it contains `(internalOnly) = true`, the capability is
internal-only. Flag this as:

> 🚨 **MISCONFIGURATION — internalOnly capability assigned to external users**: `CAPABILITY_NAME`
> is defined with `(internalOnly) = true`, which the framework silently drops from the required set
> for Brand/Retailer users — the team grant is a no-op, and endpoints requiring this capability fall
> back to their remaining capability/role checks for these users. Either the wrong capability was
> chosen, or this capability's `internalOnly` flag needs to be updated.

### Step 6: Check for new capabilities not yet assigned to any team

If a new `CapabilityEnum` value appears in a `@RequiredCapabilities` annotation but is not yet present
in any `*TeamConfiguration.kt` file, flag this as a **configuration gap**: the endpoint will be
inaccessible to everyone (403 for all users) until the capability is added to at least one team.

### Step 7: Flag same-PR capability introduction and endpoint use (deployment timing risk)

Check whether the PR simultaneously:

1. Adds a `CapabilityEnum` value to one or more `*TeamConfiguration.kt` files (granting it to a team), AND
2. Adds that same capability as a requirement on an endpoint via `@RequiredCapabilities` or an inline
   `capabilitiesClient` check in the **same PR**.

If both are present in the same PR, flag it as a **⚠️ DEPLOYMENT TIMING RISK**:

> ⚠️ **Deployment timing risk**: `CAPABILITY_NAME` is both granted to `[TEAM_NAME]` (in
> `TeamConfiguration.kt`) and required by `[ENDPOINT]` in this same PR. These changes are deployed
> independently: the sessions service (which reads TeamConfiguration) and the API service (which
> enforces `@RequiredCapabilities`) may go live at different times. If the endpoint deploys before
> the sessions service, members of `[TEAM_NAME]` will receive 403 errors until the sessions service
> catches up. Consider deploying the TeamConfiguration change first (or in a prior PR) to eliminate
> the gap.

This also applies when a brand-new `CapabilityEnum` proto value is introduced, added to a team, and
immediately used on an endpoint all within the same PR.

## Output format

Return one finding per changed location as an inline comment anchored to the specific `path:line`
in the diff. Honour the caller's schema if one is provided. If no issues are found, return nothing.

Each finding body should follow the template matching its change type:

**Endpoint change** — anchor to the `@RequiredCapabilities` annotation line:

- **Capability change**: `CAPABILITY_NAME` added / removed.
- **Teams with this capability**: `TEAM_A` (Admin), `TEAM_B` (Retailer), …
- **Net effect**: Members of [teams] can now call / can no longer call this endpoint.
- ⚠️ SENSITIVE – [reason] _(omit if not applicable)_
- 🚨 MISCONFIGURATION – [reason] _(omit if not applicable)_
- ⚠️ DEPLOYMENT TIMING RISK – [reason] _(omit if not applicable)_

**Team configuration change** — anchor to the added/removed `CapabilityEnum.X` line:

- **Team capability change**: `CAPABILITY_NAME` added / removed from `TEAM_NAME`.
- **Endpoints affected**: `[HTTP METHOD] /api/path` (`File.kt:line`), …
- **Other teams retaining this capability**: [list, or omit if none] _(for removals)_
- **Net effect**: Members of `TEAM_NAME` [gain / lose] access to these endpoints.
- ⚠️ SENSITIVE – [reason] _(omit if not applicable)_
- 🚨 MISCONFIGURATION – internalOnly capability assigned to external team _(omit if not applicable)_

**Inline capabilitiesClient change** — anchor to the `hasCapabilities` call line:

- **Inline capability check** added / removed.
- **Capability**: `CAPABILITY_NAME`
- **Teams with this capability**: `TEAM_A`, `TEAM_B`
- **Net effect**: [who is now restricted / who now has wider access]

**Configuration gap** — anchor to the `@RequiredCapabilities` annotation line:

- ⚠️ **Configuration gap**: `CAPABILITY_NAME` is required by this endpoint but is not assigned to
  any team. This endpoint will return 403 for all users until a team is configured.

**Deployment timing risk** — anchor to the `@RequiredCapabilities` annotation line or the
TeamConfiguration entry line where the requirement is introduced:

- ⚠️ **Deployment timing risk**: `CAPABILITY_NAME` is both granted to `TEAM_NAME` and required
  by this endpoint in the same PR. If the endpoint service deploys before the sessions service,
  `TEAM_NAME` members will receive 403 errors during the rollout window.

## Important rules

- Always scan the **full diff**, not just the first file.
- Do not skip a capability change because it "looks minor". List every one.
- If a team exists only in staging/test environments (indicated by `envs = Env.StagingEnvs` or
  similar), note that in the impact description.
- Be factual — do not speculate about whether a change is intentional. Report what the code does;
  let the reviewer decide if it is correct.
- If after searching you cannot determine which teams hold a capability (e.g., a brand new capability
  with no team yet), say so explicitly rather than omitting it.
- Do not comment on changes to test-only files (files under `src/test/` or `src/integrationTest/`
  or `src/componentTest/`) — capability annotations in test harnesses do not affect production access.
