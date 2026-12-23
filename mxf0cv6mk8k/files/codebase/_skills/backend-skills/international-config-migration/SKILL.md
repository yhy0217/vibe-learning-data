---
name: international-config-migration
description: >
  Migrate a legacy per-country or per-currency Setting onto the
  FAIRE_COUNTRY_CONFIGURATION / FAIRE_CURRENCY_CONFIGURATION framework,
  including the full lifecycle: data → wiring (shadow-read) → flip source
  of truth (staging then production) → cleanup. Use when migrating a
  setting to InternationalConfigurationService, when flipping a migrated
  setting to use the new source of truth, or when removing a legacy
  setting that has been migrated and baked. Trigger by passing a setting
  name (e.g. "migrate LIMITS_CONVERSION_RATE_BPS to international config")
  or trigger phrases: "migrate to international config", "migrate this
  setting to InternationalConfigurationService",
  "add to SETTINGS_MIGRATED_TO_NEW_CONFIG_FRAMEWORK", "flip source of
  truth for international config", "clean up legacy international setting",
  "expose international config to FE", "frontend still reads this setting",
  "per-service API for international configuration".
metadata:
  id: 900e3c88-476d-4a44-86fc-b8413b771a52
  version: 6
  product_area: INTERNATIONALIZATION
---

# International Configuration Migration Skill

Use this skill when migrating a specific legacy per-country or per-currency `ConfigurationSetting`
onto the `FAIRE_COUNTRY_CONFIGURATION` / `FAIRE_CURRENCY_CONFIGURATION` framework. Pass the
setting name to anchor the migration (e.g. "migrate LIMITS_CONVERSION_RATE_BPS"). Covers the full
lifecycle — data backfill, wiring with shadow-read, flipping the source of truth, and final
cleanup.

---

## 1. Background

This skill covers migrating a per-country or per-currency `ConfigurationSetting` from the legacy
Settings framework into two structured proto-backed settings:

- **`FAIRE_COUNTRY_CONFIGURATION`** — `Map<countryCode, CoreCountryConfiguration>`. Defined in
  `core/core-localization/core-localization-settings/src/main/kotlin/com/faire/settings/CoreInternationalSettings.kt`.
- **`FAIRE_CURRENCY_CONFIGURATION`** — `Map<currencyCode, CoreCurrencyConfiguration>`. Same file.

The proto definitions live in
`protos/src/main/proto/faire/internationalization/core_international_configuration.proto`.
Fields whose comment says `// replaces SOME_LEGACY_SETTING` are placeholders awaiting migration.

Production code reads these via `InternationalConfigurationService` (in
`core/core-internationalization/src/main/kotlin/com/faire/core/internationalization/RealInternationalConfigurationService.kt`).
The service exposes:

- `getConfiguration(key, country?, currency?, defaultValue?)` — fetch a single typed value. Falls
  back to USD/USA when the currency/country is not in the configuration map (see pitfall H).
- `getConfigurationOrNull(key, country?, currency?)` — like `getConfiguration` but returns `null`
  when the currency/country is missing from the map or the proto field is unset. Use during cleanup
  when the legacy code threw for missing currencies (see pitfall H).
- `getConfigurationWithFallback(identifier, setting, country?, currency?, …)` — fetch both legacy
  and new and reconcile via `runFallbackLogic`. Only usable when the legacy setting has the same
  identifier shape as the new config.
- `runFallbackLogic(legacyValue, newConfigValue, key, settingName, identifier?)` — the lower-level
  reconciliation. Use when the legacy setting's shape doesn't line up with the new config and you
  have to fetch the two values manually.

`runFallbackLogic` always logs an ERROR and returns the legacy value when legacy and new disagree.
When they agree, it returns the **new** value only if the setting name is in
`SETTINGS_MIGRATED_TO_NEW_CONFIG_FRAMEWORK` (defined in
`core/core-localization/core-localization-settings/src/settingsValues/kotlin/com/faire/settings/CoreInternationalSettingsConfigurationModule.kt`);
otherwise it returns the legacy value. See section 5 for how this gates the staged rollout.

The framework's type-safe handles live in
`core/core-internationalization/core-internationalization-api/src/main/kotlin/com/faire/core/internationalization/InternationalConfigurationType.kt`
(each migrated value gets a singleton object that extends `InternationalConfigurationType<V>`).

Both settings are backend-only: neither declaration passes an `exposeToPages` parameter, so their
values are never serialized to any client. Frontend and other non-backend consumers cannot read a
migrated field directly and need a per-service API. See
[`references/frontend-consumers.md`](references/frontend-consumers.md).

---

## 2. Target identification

Determine the target proto field for the setting being migrated:

- **If the field already exists** in `core_international_configuration.proto` with a
  `// replaces LEGACY_SETTING_NAME` comment: confirm the field name, proto type, and which
  message it lives in.
- **If the field does not exist yet**: add it to the appropriate message
  (`CoreCountryConfiguration` for per-country, `CoreCurrencyConfiguration` for per-currency)
  with a `// replaces LEGACY_SETTING_NAME` comment, choosing a proto type that matches the
  legacy value type. Follow proto field compatibility rules in AGENTS.md (sequential field
  numbers, no `reserved` declarations for new fields). This addition goes in PR 1 (data).

Regardless of which case applies, confirm:

- Whether it is `optional bool` / `optional int64` (nullable at runtime) or `repeated …`
  (always non-null).
- Whether the target field lives in `CoreCountryConfiguration` (per-country) or
  `CoreCurrencyConfiguration` (per-currency).

---

## 3. Reference PRs (read before writing any code)

- [**#235932**](https://github.com/Faire/backend/pull/235932) — Migrate `R2B_REWARD_CONFIG_220725`.
  Uses `runFallbackLogic` directly because the legacy shape
  (`Map<CurrencyUnit, R2BRewardConfig>`) doesn't match the per-currency shape.
- [**#272601**](https://github.com/Faire/backend/pull/272601) — Configure `conversionRateLimits`
  values for every currency (data-only PR).
- [**#272245**](https://github.com/Faire/backend/pull/272245) — Migrate
  `LIMITS_CONVERSION_RATE_BPS` reads. Type wiring + read-site migrations +
  tests. The conservative staged rollout (shadow-read → staging migrated list → production migrated
  list) is documented here. The staging-first pattern means: add the setting name to the
  staging list only in one PR, bake it until zero conflicts appear in staging, then add it
  to the production list in a separate PR.
- [**#227568**](https://github.com/Faire/backend/pull/227568) — Cleanup PR for an earlier
  migration. Shows the long-term shape once cleanup is done.
- [**#290443**](https://github.com/Faire/backend/pull/290443) — First per-service FE API (`AdminInternationalSettingsApi`). Pattern for when a
  migrated setting is still read by frontend: own-service endpoint through
  `InternationalConfigurationService`, service-owned response proto. See
  [`references/frontend-consumers.md`](references/frontend-consumers.md).

---

## 4. Investigation steps (do these before coding)

1. Find every read site of the legacy setting in the repo. **Search both backend and frontend:**
   - Backend: Grep for the symbol in `**/*.kt` and confirm all callers.
   - Frontend / other services: If the legacy setting's declaration passes `exposeToPages`, or the
     setting is read via a generic settings API, search the frontend repo (TypeScript/TSX) for the
     setting name string (e.g. `"VAT_OPTIONAL_AT_CHECKOUT_V2"`,
     `useSetting(VAT_OPTIONAL_AT_CHECKOUT_V2`,
     `settings[VAT_OPTIONAL_AT_CHECKOUT_V2`). Also search for other-service HTTP/RPC consumers.
     **The new intl-config settings are never serialized to a client; do not add `exposeToPages`
     to them.** FE cannot switch to an `ICoreCountryConfiguration` page-payload field.
     If any non-backend consumer exists, add or extend the **owning service's** international
     config API in this lifecycle (see [`references/frontend-consumers.md`](references/frontend-consumers.md)).
     The frontend PR that stops reading the legacy setting is separate, and **the backend
     cleanup PR cannot land until that API exists and all frontend callsites are migrated.**
     List the callsites and the endpoint path in the PR description.
   - Migrate **all** in-process backend read sites in PR 2.
2. Read the legacy setting's definition. Note the identifier type (e.g. `Country`, `CurrencyUnit`,
   `SessionData`, `NoIdentifier`) and the value type.
3. Compare the legacy identifier+value shape to the new field's shape:
   - **Same shape** (e.g. legacy is `Setting<Boolean, Country>` and new is per-country `Boolean`):
     use `internationalConfigurationService.getConfigurationWithFallback(…)`.
   - **Different shape** (e.g. legacy is `Setting<Map<CurrencyUnit, Long>, NoIdentifier>` and new
     is per-currency `Long`): use the manual pattern — fetch legacy, resolve country/currency,
     call `internationalConfigurationService.runFallbackLogic<V, I>(…)`. Mirror what
     `RealLimitConversionRates.getConversionRateBps` does in
     `core/core-localization/src/main/kotlin/com/faire/core/localization/RealLimitConversionRates.kt`.
4. List in your plan exactly which backend read sites you'll touch and which pattern each one
   needs, plus a separate list of any frontend / other-service callsites and whether the owning
   service already has an international-config endpoint to extend.

---

## 5. Full lifecycle — data → wiring → flip → cleanup

A complete migration is a chain of small, reviewable PRs spanning four phases.
**Do not bundle phases.** Each phase has a clear exit criterion before the next can start.

| Phase                   | PR(s)                                  | Purpose                                                                                                                         | Production behavior change                             |
| ----------------------- | -------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------ |
| 1. Data                 | PR 1                                   | Backfill `<protoFieldName>` on every per-`<currency\|country>` config.                                                          | None.                                                  |
| 2. Wiring               | PR 2 (stacked on PR 1)                 | Add the typed key, refactor read sites to dual-read with `runFallbackLogic`, migrate tests. Ships in **shadow-read mode**.      | None.                                                  |
| 3. Flip source of truth | PR 3 (staging), then PR 4 (production) | Add `<LEGACY_SETTING_NAME>` to `SETTINGS_MIGRATED_TO_NEW_CONFIG_FRAMEWORK` — staging first, then production after a clean bake. | When legacy and new agree, reads return the new value. |
| 4. Cleanup              | PR 5                                   | Remove `runFallbackLogic`, the legacy setting, FSL, test-default overrides, and both migrated-list entries.                     | Legacy code path gone.                                 |

Full per-phase checklists, preconditions, and rollback steps: [`references/lifecycle.md`](references/lifecycle.md).

---

## 6. Branch naming and git operations

- All branches must be all-lowercase. Use `git checkout green && git reset --hard origin/green && git checkout -b <user-handle>/short-feature-name` (the AGENTS.md approach).
- Always set the PR base to `main` (or to the previous PR's branch when stacking).
- Never push to `main` or `green*`.

---

## 7. Build, lint, test

- Run `bazel build` over affected targets to confirm Kotlin compilation.
- Run `bazel test` for any test targets you create or modify.
- Run `./tools/hooks/pre-commit-or-push-hook.sh commit` before pushing. Fix Detekt warnings rather
  than suppressing.
- **Before pushing**, run `bazel test //<all affected integration test targets>` locally. The
  conflict-log blast radius is invisible to `bazel build` but caught by `FaireTestRule` at test run
  time (see pitfall B).

---

## 8. Common pitfalls

See [`references/pitfalls.md`](references/pitfalls.md) for the full list.
Key ones to check before submitting:

- **A** Optional proto fields are nullable — populate every entry in PR 1.
- **B** `FaireTestRule` fails on conflict ERROR logs — align `defaultTestValue` and new-config defaults.
- **C** Test fixtures constructing `Core*Configuration` directly → NPE risk after migration.
- **D** Component tests need `CoreInternationalizationModule` once a constructor dep is added.
- **G** `countryGroup(...)` in the legacy FSL — check retailer vs brand country before proceeding.
- **H** `getConfiguration` silently falls back to USD — use `getConfigurationOrNull` when legacy threw for missing currencies.
- **Frontend consumers**: do not expose the raw intl-config settings or assume FE can read
  `ICoreCountryConfiguration`. Use a per-service API
  ([`references/frontend-consumers.md`](references/frontend-consumers.md)).

---

## 9. Acceptance criteria (per phase)

Phases 1–2 are typically completed in one task; phases 3–4 happen after monitoring windows and
are usually opened later as small follow-ups. The criteria below apply to whichever phase(s) you
are landing.

**Phase 1 — PR 1 (data)**:

- Targets `main`. Contains only the per-country/currency configuration changes plus the test
  default. Has the "settings change" label. Description calls out any country/currency whose
  value was inferred (not pulled directly from the legacy setting).

**Phase 2 — PR 2 (wiring, shadow-read)**:

- Stacked on PR 1. Contains the type wiring, the migrated read sites, the test migrations, and
  the TODO comment. **Does not** add the setting to `SETTINGS_MIGRATED_TO_NEW_CONFIG_FRAMEWORK`.
  Description explains the `runFallbackLogic` choice and links PR 1 as the prerequisite. Both PRs
  link the Jira ticket if one exists.

**Phase 3 — PR 3 (staging flip)**:

- Opened only after PR 2 is merged and production shadow-read has been clean for the bake window.
- One-line diff: `<LEGACY_SETTING_NAME>` added to the **staging** entry of
  `SettingsMigratedToNewConfig.settings` only. PR description links PR 2 and the Datadog
  query/notebook used to verify a clean bake.

**Phase 3 — PR 4 (production flip)**:

- Opened only after PR 3 is merged and the staging bake window is clean.
- One-line diff: `<LEGACY_SETTING_NAME>` added to the **production** entry. PR description links
  PR 3 and the staging bake evidence.

**Phase 4 — PR 5 (cleanup)**:

- Opened only after PR 4 is merged and the production bake window is clean.
- Removes `runFallbackLogic` at every read site, deletes the legacy setting + FSL, removes both
  staging and production migrated-list entries, reverts the per-`<currency|country>` test-default
  overrides to a uniform default, migrates tests off the shape-aware helper overload, and removes
  that overload if it was the last user. PR description links PR 4 and the production bake
  evidence.

**Cross-phase**:

- All `bazel build` and `bazel test` commands return green, including all affected integration
  test targets.
- No `@Suppress` annotations were added.
- All branches are all-lowercase, branched from `origin/green`, and PRs target `main` (PR 2's
  base may be PR 1's branch while stacked).
- **Do not skip phases.** No legacy code or tests are removed before Phase 4. No production
  source-of-truth flip happens before staging has baked.
- **Frontend / other-service prerequisite for cleanup (Phase 4 / PR 5)**: if any non-backend consumer
  reads the legacy setting, the cleanup PR cannot land until (1) the owning service exposes
  those fields on its own international-config endpoint via `InternationalConfigurationService`
  and (2) every frontend / other-service callsite has switched to that endpoint. **Do not**
  migrate FE onto `ICoreCountryConfiguration` page payload. List callsites and the endpoint in
  the PR 2 description. Details:
  [`references/frontend-consumers.md`](references/frontend-consumers.md).

---

## 10. When you're done

For whichever phase(s) you land, include in your final summary:

**For PRs 1–2 (data + wiring)**:

- Links to both PR URLs.
- A small table summarizing per-country/per-currency values you set (so the reviewer can
  spot-check correctness).
- A list of every read site you migrated, plus the pattern
  (`getConfigurationWithFallback` vs manual `runFallbackLogic`) used at each.
- Whether the setting has frontend / other-service consumers; if so, the owning-service
  endpoint path (created or extended) and remaining frontend callsites.
- A note about the setting being migrated and its epic if applicable.
- Confirmation that `bazel test //<all affected integration test targets>` returned green locally
  before pushing. The conflict-log blast radius is invisible to `bazel build` but caught by
  `FaireTestRule` at test run time.
- The Datadog query reviewers should use to monitor shadow-read divergence during the bake period
  before Phase 3 starts, parameterized for this setting:
  `"Conflicting configurations found between legacy and new system" @international_config.setting_name:<LEGACY_SETTING_NAME>`
  filtered to `status:error`. Expected count: zero.

**For PRs 3–4 (flip source of truth)**:

- Link to the PR and to the merged Phase 2 PR.
- Datadog evidence that shadow-read (PR 3) or staging-flip (PR 4) was clean over the bake window:
  count of `"Conflicting configurations found between legacy and new system"` ERROR logs filtered
  to `settingName = <LEGACY_SETTING_NAME>` (should be zero).
- Confirmation that exactly one list entry (staging _or_ production) was modified.

**For PR 5 (cleanup)**:

- Link to the PR and to the merged Phase 3 PRs.
- Datadog evidence that production has been clean since PR 4 over the post-flip bake window.
- Confirmation of the pre-merge grep showing no remaining references to `<LEGACY_SETTING_NAME>`.
- If the setting had frontend / other-service consumers: confirmation the owning-service
  endpoint is live and consumer repos no longer read the legacy setting name.
- Note whether the shape-aware `writeConfiguration` overload was removed or left intact for other
  in-flight migrations.
