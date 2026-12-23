# Full lifecycle — data → wiring → flip → cleanup

A complete migration is a chain of small, reviewable PRs spanning four phases. **Do not bundle
phases.** Each phase has a clear exit criterion before the next can start.

| Phase                   | PR(s)                                  | Purpose                                                                                                                                                          | Production behavior change                                                                                    |
| ----------------------- | -------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------- |
| 1. Data                 | PR 1                                   | Backfill `<protoFieldName>` on every per-`<currency\|country>` config.                                                                                           | None.                                                                                                         |
| 2. Wiring               | PR 2 (stacked on PR 1)                 | Add the typed key, refactor read sites to dual-read with `runFallbackLogic`, migrate explicit-mutator tests, align test defaults. Ships in **shadow-read mode**. | None. Both legacy and new are read; legacy is still returned. ERROR-logs on disagreement.                     |
| 3. Flip source of truth | PR 3 (staging), then PR 4 (production) | Add `<LEGACY_SETTING_NAME>` to `SETTINGS_MIGRATED_TO_NEW_CONFIG_FRAMEWORK` — staging first, then production after a clean bake.                                  | When legacy and new agree, reads now return the new value. ERROR-log safety net stays intact on disagreement. |
| 4. Cleanup              | PR 5                                   | Remove `runFallbackLogic`, the legacy setting, FSL, per-`<currency\|country>` test-default overrides, and both migrated-list entries.                            | The legacy code path is gone.                                                                                 |

## How `runFallbackLogic` interacts with `SETTINGS_MIGRATED_TO_NEW_CONFIG_FRAMEWORK`

The list (in `CoreInternationalSettingsConfigurationModule.kt`) gates one behavior: **what is
returned when legacy and new agree**.

- **Not in the list** (shadow-read): always returns `legacyValue`. ERROR-logs on disagreement.
- **In the list** (new is source of truth): returns `newConfigValue` when both agree. Still returns
  `legacyValue` and ERROR-logs on disagreement (the list does **not** suppress the safety net).

This is why the rollout is conservative: the list change is the _only_ behavior-changing step in
the entire lifecycle, and it gates exactly the "agreed values" case that the bake period proved
safe.

## PR 1 (data)

Branch from `origin/green`.

- **Before adding country entries, check how the legacy setting resolves its country:** if it is
  evaluated against the _brand's_ country (not the retailer's), `FAIRE_COUNTRY_CONFIGURATION`
  (keyed by retailer country) is the wrong home and the standard pattern does not apply — stop
  and surface this to the reviewer. See pitfall G. If it is evaluated against the retailer's
  country, proceed normally and add entries only for `SUPPORTED_COUNTRIES`.
- For every `*CountryConfiguration.kt` or currency equivalent in
  `core/core-localization/core-localization-settings/src/settingsValues/kotlin/com/faire/settings/country_configuration/countries/`
  (or `currency_configuration/`), set the new field to the correct value for that
  country/currency. The values must match what the legacy setting returns today; consult the legacy
  setting's `defaultValue`, `defaultTestValue`, and the per-environment overrides in its
  `*ConfigurationModule.kt`.
- Update `DEFAULT_COUNTRY_TEST_CONFIGURATION` (or `DEFAULT_CURRENCY_TEST_CONFIGURATION`) in
  `CoreInternationalSettings.kt` with a sensible default for tests.
  - For **currency** migrations: if the legacy `defaultTestValue` is per-currency (different values
    per currency), do **not** collapse to a uniform value. Instead, `.copy()` per-currency overrides
    into `FAIRE_CURRENCY_CONFIGURATION_DEFAULT_VALUE` in `CoreInternationalSettings.kt`, matching
    the legacy's `defaultTestValue` exactly. Add a `TODO` noting the override can collapse back to
    the uniform default once the legacy setting is removed. This prevents "Conflicting
    configurations" ERROR logs in tests that inherit default configurations for non-default
    currencies.
- If a country/currency exists in the new map but not in any legacy lookup table, choose a
  defensible default and call this out in the PR description.
- **No code reads the new field yet — this PR has no behavioral effect.**
- This PR will receive the `fsl-setting-change` label and require approvals on
  **Settings - PRERELEASE** / **Settings - PRODUCTION**. Note this in the PR body.

## PR 2 (wiring, stacked on PR 1)

Branch rebased onto PR 1's branch. PR base = PR 1's branch.

1. In `InternationalConfigurationType.kt`, add `object MyNewKey : InternationalConfigurationType<V>`.
2. In `RealInternationalConfigurationService.kt`, add the new key to `COUNTRY_CONFIGURATION_KEYS`
   (or `CURRENCY_CONFIGURATION_KEYS`) and add a case in the corresponding
   `getConfigurationFor*` function returning the proto field.
3. In `RealInternationalConfigurationService.getSettingNameFromConfigurationKey`, add a mapping:
   `MyNewKey -> "LEGACY_SETTING_NAME"`.
   **This is only for same-shape migrations (e.g. `Setting<Boolean, Country>` against per-country
   `Boolean`).** When the mapping exists, `internationalConfigurationTestHelper.writeConfiguration(key, values, defaultValue)`
   atomically writes both the legacy FSL and the new framework in one call, removing the need for a
   manual `settingsMutator.writeConfiguration(...)` alongside the helper call. For shape-mismatched
   migrations (e.g. `Setting<Map<CurrencyUnit, Long>, NoIdentifier>`) do **not** add the mapping —
   see "Handling shape-mismatched legacy settings" below.
4. In `InternationalConfigurationTestHelper.kt`, add the corresponding case in
   `setCountryConfiguration` (or `setCurrencyConfiguration`) so tests can override the value.
5. Update `BUILD.bazel` if new dependency edges require it.
6. Migrate every legacy read site:
   - **Same-shape sites**: replace `settings.get(identifier, LEGACY_SETTING)` with
     `internationalConfigurationService.getConfigurationWithFallback(identifier = …, setting = LEGACY_SETTING, country = …)`.
   - **Different-shape sites**: read legacy and new manually, call
     `internationalConfigurationService.runFallbackLogic<V, IdentifierType>(legacyValue = …, newConfigValue = …, key = MyNewKey, settingName = LEGACY_SETTING.name, identifier = …)`.
     Specify generic type parameters explicitly — the compiler cannot infer `I` when `identifier`
     defaults to `null`.
   - **Choose `getConfiguration` vs `getConfigurationOrNull` for the new-config read** based on the
     legacy behavior (see pitfall H). If the legacy read threw for missing currencies (e.g.
     `Map.getValue(currency)`), use `getConfigurationOrNull` with an explicit throw. If the legacy
     read had a safe fallback (e.g. `map[currency] ?: 1L`), use `getConfiguration`.
7. Add a `TODO` comment above the legacy setting declaration using the format:
   `// TODO(<handle>, <date ~2 months out>, <cleanup-jira-ticket>): remove this setting once <NewKey> is fully rolled out.`
   Example: `// TODO(kanikaarora, 2026-12-24, FD-352477): remove this setting once ReducedRatesForProductsEnabled is fully rolled out.`
   If the setting has non-backend consumers (it declares `exposeToPages`, is read through a
   generic settings API, or another service reads it over HTTP/RPC), the cleanup prerequisite is
   a **per-service international-config API plus the
   frontend/other-service migration**, not just the backend bake period. FE cannot read
   `ICoreCountryConfiguration` from page payload — see
   [`frontend-consumers.md`](frontend-consumers.md).
8. **Do not** add unit tests for the migrated read sites. PR #235932 and PR #272245 both rely
   entirely on existing integration tests to cover the migrated code paths. Stubbed unit tests for
   `runFallbackLogic` behavior are redundant with the framework's own
   `RealInternationalConfigurationServiceUnitTest`, and the seam between legacy/new is exercised by
   every integration test that creates a non-USD/non-default-country retailer.
9. **Do not add the legacy setting name to `SETTINGS_MIGRATED_TO_NEW_CONFIG_FRAMEWORK` in this PR.**
   Ship in pure **shadow-read mode**: production code reads both legacy and new sources,
   `runFallbackLogic` always returns the legacy value on conflict, and the
   `"Conflicting configurations…"` ERROR log is the signal used to detect drift during the bake
   period. The migrated-list entries are added in PR 3 (staging) and PR 4 (production) below,
   after the bake period is clean. The pattern: staging list first (one PR), monitor for zero
   conflicts, then production list (separate PR).
10. Migrate every integration test that explicitly mutates the legacy setting (see pitfall C below).
11. **If FE or another service reads the legacy setting**, add or extend the owning service's
    international-config endpoint in this PR (or a stacked sibling). Dual-read through
    `InternationalConfigurationService`; do not add `exposeToPages` to the intl-config settings. Follow
    [`frontend-consumers.md`](frontend-consumers.md). The frontend switch off the legacy setting
    is a separate frontend PR and is a PR 5 prerequisite.

### Handling shape-mismatched legacy settings

If the legacy setting's shape (value type + identifier) doesn't match the new config's
per-currency/per-country shape — e.g. `<Map<CurrencyUnit, Long>, NoIdentifier>` against
per-currency `Long` — the test helper's existing
`writeConfiguration(key, values, defaultValue)` overload cannot be used. Faire's setting framework
will reject per-currency-segmented writes to `NoIdentifier` settings with
`BadRequestException: NoIdentifier settings cannot have audience criteria using: [currency]`.
Instead:

- Use the **shape-aware** `writeConfiguration` overload on `InternationalConfigurationTestHelper`:

  ```kotlin
  fun <S, V> writeConfiguration(
      setting: EnumLikeTypedSetting<S, *>,
      key: InternationalConfigurationType<V>,
      legacyValues: S,
      newConfigValues: Map<String, V>,
      defaultValue: V,
  )
  ```

  Tests pass the legacy setting + its native value (e.g. the whole `Map<CurrencyUnit, Long>`)
  explicitly. The helper writes the legacy via `writeSingleValue` (no segments, no audience
  criteria) and the new framework via per-currency segments. Both sides get the shape they expect.

- **Do not** add the `LegacySettingName ↔ NewKey` mapping in
  `getSettingNameFromConfigurationKey` / `getConfigurationKeyFromSettingName` for shape-mismatched
  migrations. The mapping triggers the old overload's per-currency-segment write to the legacy
  setting and reproduces the validation rejection.
- When a test needs to enable a setting for all countries in a `countryGroup`, use
  `CountryGroup.EUROPE.getMemberCountries().associate { it.iso3166alpha3.name to true }` (or the
  equivalent for the relevant group) rather than listing only specific countries. This ensures the
  test-time legacy FSL and new framework values both cover the full group that the production FSL
  uses, preventing spurious `"Conflicting configurations"` ERROR logs if an unlaunched group member
  is encountered during the test run.
- If the test scenario needs a new currency that isn't already in `FAIRE_CURRENCY_CONFIGURATION`
  (e.g. `JPY` when only the standard set is configured), call the helper's
  `addCurrencySupport(currency: com.faire.proto.currency.CurrencyUnit)` before the
  `writeConfiguration` call. This mirrors `addCountrySupport` for countries.

## PR 3 (flip staging, stacked on PR 2 once PR 2 is merged)

Branch from `origin/green` after PR 2 has merged. The diff is **one line**.

**Preconditions** — do not open PR 3 until all of these are true:

- [ ] PR 2 (wiring) is merged to `main`.
- [ ] Production Datadog shows **zero** `"Conflicting configurations found between legacy and new
system"` ERROR logs filtered to `settingName = <LEGACY_SETTING_NAME>` over a meaningful
      monitoring window in production. Production is still reading the legacy value, so this is
      pure shadow-read signal — it directly measures whether the new framework's data agrees with
      the legacy setting.
- [ ] No FSL change has landed since PR 2 that altered `<LEGACY_SETTING_NAME>`'s production values
      without a matching update to `Core<Currency|Country>Configuration` in PR 1's data files.

If any precondition fails, fix it first (typically a follow-up data PR to align values) and
re-monitor before opening PR 3.

**The change**: in `CoreInternationalSettingsConfigurationModule.kt`, add
`"<LEGACY_SETTING_NAME>"` to the **staging** entry of `SettingsMigratedToNewConfig.settings` only.
Do not touch the production entry.

**After PR 3 merges — monitor staging**:

- `"Conflicting configurations…"` ERROR logs filtered to `settingName = <LEGACY_SETTING_NAME>`.
  Expected: **zero**. (The list change doesn't suppress the safety net, so any divergence still
  surfaces.)
- Any user-facing or downstream metric tied to the legacy setting. Expected: **no shift** from
  baseline.

If divergence appears in staging, open a revert PR removing the entry, investigate the underlying
data drift, and re-attempt PR 3 once corrected. Do **not** proceed to PR 4 until staging is clean.

## PR 4 (flip production, after PR 3 bake is clean)

Branch from `origin/green`. Again **one line**.

**Preconditions**:

- [ ] PR 3 is merged and the staging bake window is clean.
- [ ] No new shadow-read divergence in production since PR 3.

**The change**: in the same file, add `"<LEGACY_SETTING_NAME>"` to the **production** entry of
`SettingsMigratedToNewConfig.settings`. The staging entry stays.

**After PR 4 merges — monitor production**:

- Same checks as PR 3, in production.
- If divergence appears, open a revert PR removing the production entry only (keep the staging
  entry); investigate, fix data drift, and re-attempt.

PR 4's clean bake is the green light for the cleanup phase.

## PR 5 (cleanup, after PR 4 bake is clean)

Branch from `origin/green`. This is a single focused PR that removes every trace of the legacy
setting.

**Preconditions**:

- [ ] `<LEGACY_SETTING_NAME>` is in **both** staging and production migrated-list entries (from
      PRs 3 and 4) and has been there long enough to monitor production.
- [ ] Production Datadog shows **zero** `"Conflicting configurations…"` ERRORs for
      `settingName = <LEGACY_SETTING_NAME>` over the post-PR-4 bake window.
- [ ] No remaining production code reads the legacy setting outside the `runFallbackLogic` call
      sites introduced in PR 2 (repo grep to confirm).
- [ ] If the legacy setting had non-backend consumers: the owning-service endpoint is live and
      those callsites no longer read `<LEGACY_SETTING_NAME>` (frontend repo grep to confirm).
      See [`frontend-consumers.md`](frontend-consumers.md).

If any precondition fails, stop and surface. Do not proceed.

**Changes**:

1. **Remove `runFallbackLogic` at every production read site.** Collapse the dual-read into a
   direct read of the new framework, keeping the `getConfiguration` vs `getConfigurationOrNull`
   choice made in PR 2 (see pitfall H). Remove the legacy read and `runFallbackLogic` call.

   If the helper now collapses to a single expression with one call site, inline it. Remove the
   `Settings` injection from the class if it was only there for the legacy setting; remove imports
   of `<LEGACY_SETTING_NAME>`; remove any `?: <safeDefault>` Elvis that only existed for the
   legacy lookup.

2. **Delete the legacy setting** from `InternationalSetting.kt` (or wherever it lives), including
   the `TODO(...)` comment added in PR 2.
3. **Delete the FSL/settings-values entries** for `<LEGACY_SETTING_NAME>`. Grep across
   `**/*.fsl`, `**/*.kt`, `**/*.kts` under `settingsValues/` directories.
4. **Remove the migrated-list entries.** Take `"<LEGACY_SETTING_NAME>"` out of **both** staging
   and production `SettingsMigratedToNewConfig.settings` in
   `CoreInternationalSettingsConfigurationModule.kt`. Without the legacy setting present, the
   gate is dead config.
5. **Revert the per-`<currency|country>` test-default overrides** in `CoreInternationalSettings.kt`.
   Remove the `.copy(<protoFieldName> = ...)` overrides on `FAIRE_<CURRENCY|COUNTRY>_CONFIGURATION_DEFAULT_VALUE`
   and instead set a single uniform default for `<protoFieldName>` on
   `DEFAULT_<CURRENCY|COUNTRY>_TEST_CONFIGURATION`. Remove the cleanup `TODO`. This is safe now
   because `runFallbackLogic` is gone — divergence between legacy and new test defaults can no
   longer trigger ERROR logs.
6. **Migrate test call sites** off the shape-aware `writeConfiguration` overload. Switch each call
   from the `(setting, key, legacyValues, newConfigValues, defaultValue)` form to the plain
   `(key, values, defaultValue)` form that only writes the new framework. Remove imports of
   `<LEGACY_SETTING_NAME>` from those tests.
7. **Remove the shape-aware overload** from `InternationalConfigurationTestHelper.kt` **only if
   no other migration still uses it**. Search for callers; if yours was the last, delete it.
8. **Drop now-unused build deps.** If a module added the Bazel dep
   `"//core/core-internationalization/core-internationalization-api/src/main/kotlin:core_internationalization_api"`
   solely for `<NewConfigKeyName>` / `InternationalConfigurationService`, and the module still needs
   it post-cleanup, leave the dep. Only remove deps whose last usage actually disappears.

**Common cleanup errors**:

| Error                                                       | Root cause                                                              | Fix                                                                                                                               |
| ----------------------------------------------------------- | ----------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------- |
| `Unresolved reference: <LEGACY_SETTING_NAME>` in production | Leftover import or call.                                                | Replace the call with `internationalConfigurationService.getConfiguration(...)`.                                                  |
| `Unresolved reference: <LEGACY_SETTING_NAME>` in tests      | Test still writes the legacy setting directly.                          | Migrate to the plain `internationalConfigurationTestHelper.writeConfiguration` overload (step 6).                                 |
| Test fails with a stale value after step 5                  | Test relied on the per-`<currency\|country>` override that got removed. | Add a local `internationalConfigurationTestHelper.writeConfiguration(...)` in that test's setup with the value it actually needs. |
| Compile error after deleting an FSL file                    | Another file referenced the deleted path.                               | Search for the file name across the repo; remove the dangling reference.                                                          |

**Self-check before opening PR 5**:

- [ ] No remaining references to `<LEGACY_SETTING_NAME>` anywhere (grep `**/*.kt`, `**/*.kts`,
      `**/*.fsl`, `**/BUILD.bazel`).
- [ ] Non-backend consumers (if any) read the owning-service endpoint, not the deleted setting.
- [ ] No remaining `runFallbackLogic` calls with `key = <NewConfigKeyName>`.
- [ ] `<LEGACY_SETTING_NAME>` removed from **both** staging and production migrated lists.
- [ ] `FAIRE_<CURRENCY|COUNTRY>_CONFIGURATION_DEFAULT_VALUE` no longer carries per-`<currency|country>`
      `<protoFieldName>` overrides.
- [ ] No tests import `<LEGACY_SETTING_NAME>`.
- [ ] Shape-aware helper overload removed if you were the last user (else left intact).
- [ ] All affected module builds pass; affected integration tests pass.

---
