# Common pitfalls

## A. Optional proto fields are nullable in Kotlin

If your new `InternationalConfigurationType` is non-nullable but the proto field is `optional`, every
entry in the map must populate the field. PR 1 must populate every country/currency, including ones
that historically had no entry in the legacy setting (give them a defensible default and flag in PR
description).

## B. FaireTestRule fails on unexpected ERROR logs

`FaireTestRule` fails tests on unexpected ERROR logs. The
`"Conflicting configurations found between legacy and new system"` log is one of those. Anywhere
that production code reads a migrated value through `runFallbackLogic` with **disagreeing** values
will trip the rule and fail tests transitively — even tests that don't assert anything about the
migrated setting.

Two distinct cases to handle:

1. **Tests that explicitly mutate the legacy setting** (e.g.
   `settingsMutator.writeSingleValue(SOME_SETTING, …)`) need to be migrated to the new shape-aware
   `writeConfiguration` overload so the legacy and new values are written in lockstep. List every
   such test and migrate them all in PR 2.
2. **Tests that inherit the test defaults** — i.e. don't touch the setting at all but transitively
   read a value — need the legacy `defaultTestValue` and the new framework's
   `FAIRE_CURRENCY_CONFIGURATION_DEFAULT_VALUE` (or `FAIRE_COUNTRY_CONFIGURATION_DEFAULT_VALUE`) to
   agree out of the box. If `DEFAULT_CURRENCY_TEST_CONFIGURATION` has a uniform value for the new
   field but the legacy `defaultTestValue` is per-currency, every test that touches a non-default
   retailer will fail the rule. Fix this by `.copy()`-ing per-currency overrides into
   `FAIRE_CURRENCY_CONFIGURATION_DEFAULT_VALUE` in `CoreInternationalSettings.kt`, matching the
   legacy's per-currency `defaultTestValue` exactly. Add a `TODO` noting the override can collapse
   back to the uniform default once the legacy setting is removed.

Reference: PR #272245 had ~50 such transitive failures (e.g. `ChatBotApiTest`,
`LocaleKeyProviderTest`, `RetailerRestrictionServiceTest`) before alignment; aligning the defaults
fixed all of them without touching any test file.

## C. Test fixtures that construct `CoreCurrencyConfiguration` / `CoreCountryConfiguration` directly

Test fixtures that build these via the proto constructor (not through the helper) will not set new
fields automatically. After the migration adds a non-nullable read, any such fixture will NPE on the
cast inside `getConfigurationForCurrency` / `getConfigurationForCountry` because the proto field is
`optional` (Kotlin `V?`) and the framework casts to `V` (`Long`, `Boolean`, …).

Find every such fixture (search for direct `CoreCurrencyConfiguration(…)` /
`CoreCountryConfiguration(…)` construction in test sources) and add the new field with its
legacy-default value.

Example from PR #272245: `RetailerShopifyTestUtils.initializeSettingsBeforeSignUp()` builds 5
`CoreCurrencyConfiguration` entries directly; each needed `conversionRateLimits = <legacy default
for that currency>` added. Failing to do this causes NPEs in tests like
`BrickAndMortarRetailerSignUpTermsTest`, `InternalRetailersApiTest`, `LimitsCalculatorTest`.

## D. Guice bindings in component tests

Component tests that build a minimal Guice injector via
`BackendComponentTestRule.Builder().addModules(…)` won't have `InternationalConfigurationService`
bound after the migration introduces a constructor dependency on it. Find such component tests and
add `.addModules(CoreInternationalizationModule)` to their rule definitions. Add
`"//core/core-internationalization/src/main/kotlin:core_internationalization"` to the `deps` of the
affected component test target in its `BUILD.bazel`.

Example from PR #272245: `DiscoveryTermsEligibilityDynamoUpdateComponentTest` needed this.

## E. `MustHaveTypedSessionWithDbEntity` in tests

Detekt's `MustHaveTypedSessionWithDbEntity` will reject any helper function with a return type that
extends `DbEntity` and no `WriteSession` parameter. Inline `mockk<Db…> { … }` blocks at each test
call site instead of factoring them into a helper.

## F. Non-USD / non-default short-circuits in existing read sites

Some read sites guard with an early return before calling the legacy setting:

```kotlin
if (currency == null || currency == CurrencyUnit.USD) return usdDefault
val value = settings.get(currency, SOME_SETTING)
```

Preserve that short-circuit in the migrated code and add a comment explaining what it protects.
Without the comment, the cleanup PR author may remove it not knowing it guards a specific case
where the `InternationalConfigurationService` fallback would return a different value.

## H. `getConfiguration` silently falls back to USD — choose the right method in PR 2

`getConfiguration` falls back to USD/USA when the currency/country is not in
`FAIRE_CURRENCY_CONFIGURATION` / `FAIRE_COUNTRY_CONFIGURATION`. This differs from legacy code that
used `Map.getValue(key)`, which throws `NoSuchElementException` for missing entries.

Decide in PR 2 (wiring) which method to use for the new-config read in the `runFallbackLogic`
call. This choice carries through to PR 5 (cleanup) when `runFallbackLogic` is removed and the
new-config read becomes the only read.

- **Legacy had a safe fallback** (e.g. `map[currency] ?: 1L`): use `getConfiguration`, optionally
  passing `defaultValue` to match the legacy fallback.
- **Legacy threw for missing currencies** (e.g. `Map.getValue(currency)`): use
  `getConfigurationOrNull` with an explicit throw to preserve that contract:

```kotlin
val newConfigValue = internationalConfigurationService.getConfigurationOrNull(
    key = MyNewKey,
    currency = currency,
) ?: throw NoSuchElementException("No value configured for $currency")
```

## G. Legacy setting uses `countryGroup(...)` — check which entity's country it uses

If the legacy FSL uses `countryGroup(CountryGroup.EUROPE)` (or any other group), **first determine
whether the setting is evaluated against the retailer's country or the brand's country.** This
dictates whether the standard migration pattern applies at all.

**Case 1 — retailer's country:** Only add entries for `SUPPORTED_COUNTRIES` in PR 1 (the
launched retailer countries). Unlaunched countries in the group will never be looked up because
`FAIRE_COUNTRY_CONFIGURATION` is keyed by retailer country and those retailers don't exist yet.
The standard lifecycle applies.

**Case 2 — brand's country:** Brands are live in far more countries than `SUPPORTED_COUNTRIES`
(the launched retailer countries). Adding only `SUPPORTED_COUNTRIES` entries will still diverge
for brands in European countries not in `SUPPORTED_COUNTRIES`. `FAIRE_COUNTRY_CONFIGURATION`
(keyed by retailer country) is the wrong home for a brand-country-keyed setting. **Do not
migrate this setting using the standard lifecycle.** Surface the blocker to the reviewer before
proceeding.
Reference: PR [#275851](https://github.com/Faire/backend/pull/275851)
(`ENABLE_REDUCED_RATES_FOR_PRODUCTS_220315` was reverted from this pattern for exactly this
reason).

## I. Frontend still reads the legacy setting — do not expose intl config to pages

`FAIRE_COUNTRY_CONFIGURATION` / `FAIRE_CURRENCY_CONFIGURATION` declare no `exposeToPages`
parameter, so their values are never serialized to a client. Do not add the parameter to them. FE
cannot migrate onto `ICoreCountryConfiguration` in the page payload. Add or extend a
**per-service** API that dual-reads through `InternationalConfigurationService`. See
[`frontend-consumers.md`](frontend-consumers.md) and
[PR #290443](https://github.com/Faire/backend/pull/290443).

---
