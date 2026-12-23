# Frontend and cross-service consumers

A setting reaches clients only when its declaration passes an `exposeToPages = exposeToPages(...)`
parameter naming the clients to serialize the value to (e.g. `PUBLIC, RETAILER_WEB, ADMIN_WEB`).
The framework then ships that value in the page payload those clients receive.

`FAIRE_COUNTRY_CONFIGURATION` and `FAIRE_CURRENCY_CONFIGURATION` declare no such parameter, so
their values are never sent to any client. **Do not add the parameter to them.** Every field
migrated into these settings covers many product areas at once, so exposing them would ship one
team's config to every client that loads a page, with no per-field access control.

That means frontend code cannot read a migrated field from page payload, and there is no
`ICoreCountryConfiguration` / `ICoreCurrencyConfiguration` object on the client to read it from.
Every non-backend consumer needs a backend read in front of it.

Proposal:
[Per-Service APIs for International Configuration Consumers](https://www.notion.so/faire/Proposal-Per-Service-APIs-for-International-Configuration-Consumers-3c62efb5c25a80ea8b55d6cbc567faea).

## When this applies

During investigation (section 4 of the skill), treat a setting as having non-backend consumers if any of
these is true:

- The legacy setting declares `exposeToPages` and frontend TypeScript/TSX reads it
  (`useSetting(LEGACY_SETTING)`, `settings[LEGACY_SETTING]`, the setting-name string).
- Admin or another FE reads it through a generic settings API (the
  `LIMITS_CONVERSION_RATE_BPS` / FD-109846 pattern).
- Another backend service reads the legacy setting over RPC or HTTP rather than in-process.

If none of these apply, skip this reference. In-process backend callers are migrated in PR 2 as
usual.

## Pattern: one API per owning service, not per field and not one dump

Adopt **one dedicated endpoint per owning service/domain**:

- The service that owns the slice of international configuration (net-terms, risk, retailer
  onboarding, …) exposes **its own** endpoint for the fields it owns.
- **Do not** add `exposeToPages` to `FAIRE_COUNTRY_CONFIGURATION` /
  `FAIRE_CURRENCY_CONFIGURATION`.
- **Do not** tell FE to switch to an `ICoreCountryConfiguration` / `ICoreCurrencyConfiguration`
  field on the page payload. That object is not shipped to clients.
- **Do not** create a new bespoke endpoint per individual setting/field. If the owning service
  already has an international-config endpoint, **extend that response** with the new field.
- **Do not** centralize every service's fields behind one shared, cross-domain "intl config"
  endpoint. Ownership, auth scoping, and payload size stay bounded per service.
- The endpoint **must** go through `InternationalConfigurationService` server-side (dual-read +
  `runFallbackLogic` during the bake window). Never return the raw
  `FAIRE_COUNTRY_CONFIGURATION` / `FAIRE_CURRENCY_CONFIGURATION` maps, and never bypass the
  fallback safety net.
- Response shape is owned by the **consuming service's own proto** (e.g.
  `GetNetTermsInternationalSettingsResponse`), not a pass-through of
  `CoreCountryConfiguration` / `CoreCurrencyConfiguration`. Clients stay decoupled from
  unrelated migrations landing in those messages.

Reference implementation: [backend PR #290443](https://github.com/Faire/backend/pull/290443)
(`AdminInternationalSettingsApi`, `GET /api/net-terms/admin/international-settings`).

## How to add or extend the endpoint

Load the `endpoints-backend` skill for proto, auth, capabilities, and test-level choice. Then:

1. Identify the owning product area / service for the legacy setting.
2. Search that service for an existing international-config (or equivalent) endpoint. Extend it
   if one exists; otherwise create one in that service.
3. Add only the fields this consumer needs to the service-owned request/response proto. Use
   named proto constructors.
4. In the handler, dual-read with the same `getConfigurationWithFallback` /
   `runFallbackLogic` pattern as other PR 2 read sites. On disagreement, return the legacy
   value and let the existing ERROR log fire. Shadowing must not 500 the endpoint.
5. Auth-scope the endpoint to the same audience the legacy `exposeToPages` / admin-settings
   read had (do not widen).
6. Cover the ingress with minimum-viable integration coverage (happy path + auth boundary).
7. Land the backend endpoint **before** the frontend PR that stops reading the legacy setting,
   and **before** Phase 4 cleanup. The frontend PR is separate (frontend repo) and is a
   cleanup prerequisite, not part of backend PR 2's Kotlin read-site migration.

## Cleanup gate

Phase 4 (PR 5) cannot delete the legacy setting until:

- [ ] The owning-service endpoint exists (or was extended) and reads via
      `InternationalConfigurationService`.
- [ ] Every frontend / other-service callsite has switched off the legacy setting name.
- [ ] Repo grep of the frontend (and any other consumer repos) shows no remaining
      `LEGACY_SETTING_NAME` reads.

List those callsites and the endpoint path in the PR 2 description so reviewers see the
cleanup prerequisite.
