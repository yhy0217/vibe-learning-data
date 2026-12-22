# Localization Guidelines

## IntelliJ Tips

You will want to make sure these plugins in IntelliJ are enabled: **Properties** and
**Java Internationalization**.

When you edit a properties file, there is a "Resource Bundle" view that enables you to
view and edit a single property for all locales at once.

![Screen Shot 2021-03-26 at 10 37 59 AM](https://user-images.githubusercontent.com/41875385/112671406-58cea480-8e1f-11eb-8bf2-548d084ea5d8.png)

IntelliJ has unused property detection and will highlight properties it believes are
unused, but it does not seem totally reliable right now.

IntelliJ also has a context action to "i18nize hardcoded string literal," which you can
set up to do the find and replace more easily for you.

![Screen Shot 2021-03-26 at 10 34 11 AM](https://user-images.githubusercontent.com/41875385/112671158-11e0af00-8e1f-11eb-9a80-2f297bce39e9.png)

![Screen Shot 2021-03-26 at 10 35 41 AM](https://user-images.githubusercontent.com/41875385/112671198-1e650780-8e1f-11eb-846e-1dd2d0410891.png)

You can click on "Edit i18n template" and change the template to
`stringTranslator.get("${PROPERTY_KEY}")` (for example) to make extraction easier.

![Screen Shot 2021-03-26 at 10 53 06 AM](https://user-images.githubusercontent.com/41875385/112673043-81579e00-8e21-11eb-8bd6-ea8ffec4f576.png)

Having the proper plugins installed and using the string keys literally in the code will
enable IntelliJ to give you warnings about incorrect string keys or incorrect
parameters, e.g.

![Screen Shot 2021-03-30 at 4 53 21 PM](https://user-images.githubusercontent.com/41875385/113070932-8ba6ce80-9178-11eb-8b8b-080b869c6611.png)

![Screen Shot 2021-03-30 at 4 53 12 PM](https://user-images.githubusercontent.com/41875385/113070926-89447480-9178-11eb-97dc-d4170a85359e.png)

You can also edit strings inline with `⌘ +` and `⌘ -`

![Screen Shot 2021-04-13 at 11 34 14 AM](https://user-images.githubusercontent.com/41875385/114603177-48566080-9c4c-11eb-974e-a616aa61d61d.png)

The IntelliJ docs have more information in this [section](https://www.jetbrains.com/help/idea/internationalization-and-localization.html).

## User-facing strings

User-facing static strings should not be hard-coded directly in the code. Instead, you
should register the string as a pattern in `strings_en.properties`.
Use the `StringTranslator` class to fetch the right translation, and format variables
into the string as needed.

### Where to put new strings

Put keys in the **narrowest existing bundle of the owning service or shared library**,
not in `core-localization-api` and not in a brand-new per-submodule file.

- Used by one service → that service's bundle (e.g.
  `retailers/src/main/resources/retailers/strings_en.properties`,
  `catalogs/src/main/resources/catalogs/strings_en.properties`).
- Used by multiple services → the shared `core-*` library consumers already depend on.
- Used by an extracted service and the monolith → the service bundle or its
  `*-client` / `*-migrating` module.
- If the owning service has no bundle yet, add **one service-root bundle**. Do not
  create a `StringsBundleProvider` inside a feature submodule.

See `core/core-localization/core-localization-api/README.md` and the
`localization-strings` agent skill.

Keys should be loosely namespaced with periods and follow snake case naming conventions.

Cluster related strings together under the same namespace.

Use comments above each string to indicate to translators things that may not be obvious
about what variables represent and where a string is used.

In properties file:

```properties
# Brand promotion where {discountAmount} is a discount amount and {minimumAmount} is a minimum spend
# amount, e.g. "$10 off ... $100+"
promos.short.free_shipping_amount_off_asap={discountAmount} off and free shipping on ASAP items {minimumAmount}+
```

In Kotlin code:

```kotlin
stringTranslator.get(
    "promos.short.free_shipping_amount_off_asap",
    mapOf("discountAmount" to discountAmount, "minimumAmount" to minimumAmount),
)
```

Note: our translation pipeline will automatically create a PR with translations for other
locales, e.g. `strings_de.properties` and `strings_fr.properties`.
You should merge this PR into your PR before merging your PR into main.

We recommend using the whole key as a string to make it easier to search the code base
and detect if a particular string is still needed as well as take advantage of
IntelliJ's resource bundle editing functionality, even if this pattern may be more
verbose.

```kotlin
    // For example, do this:

    val messageKey = when (dbAlertBanner.retailer?.paymentTerm) {
      PaymentTerm.HOLD_ON_PLACEMENT, PaymentTerm.PAYMENT_ON_SHIPMENT -> "alert_banners.payment_plan_completed.message.pay_on_ship"
      PaymentTerm.NET90_ON_FIRST_ORDER, PaymentTerm.NET90 -> "alert_banners.payment_plan_completed.message.net_90"
      PaymentTerm.CONSIGNMENT -> "alert_banners.payment_plan_completed.message.consignment"
      PaymentTerm.NET60, PaymentTerm.NET60_ON_FIRST_ORDER -> "alert_banners.payment_plan_completed.message.net_60"
      PaymentTerm.NET30 -> "alert_banners.payment_plan_completed.message.net_30"
      PaymentTerm.INSTALLMENTS -> "alert_banners.payment_plan_completed.message.installments"
      PaymentTerm.UNSPECIFIED -> throw IllegalStateException("Unexpected term $this")
      else -> throw IllegalStateException("Unexpected term $this")
    }

    // instead of this:

    val messageKeySuffix = when (dbAlertBanner.retailer?.paymentTerm) {
      PaymentTerm.HOLD_ON_PLACEMENT, PaymentTerm.PAYMENT_ON_SHIPMENT -> "pay_on_ship"
      PaymentTerm.NET90_ON_FIRST_ORDER, PaymentTerm.NET90 -> "net_90"
      PaymentTerm.CONSIGNMENT -> "consignment"
      PaymentTerm.NET60, PaymentTerm.NET60_ON_FIRST_ORDER -> "net_60"
      PaymentTerm.NET30 -> "net_30"
      PaymentTerm.INSTALLMENTS -> "installments"
      PaymentTerm.UNSPECIFIED -> throw IllegalStateException("Unexpected term $this")
      else -> throw IllegalStateException("Unexpected term $this")
    }
    val messageKey = "alert_banners.payment_plan_completed.$messageKeySuffix"
```

If you are writing a new constructor or function where one of the parameters is a string
key, you can annotate it with `@PropertyKey(resourceBundle = "strings")`. This will
enable IntelliJ to highlight incorrect or missing key values in red:

![Screen Shot 2021-04-15 at 4 37 39 PM](https://user-images.githubusercontent.com/41875385/114951943-39b5a800-9e0a-11eb-8058-fc71f208e279.png)

Error messages that are never intended to be seen by a user and are an indication of
developer error do not need to be translated.

### Descriptions

Comments on the line before a string definition will be included as context for
translators — try to be as verbose as possible to get the best possible
translations.

```properties
# This is a tag line advertising local shopping
welcome.message=The future is local
```

### Named Placeholders

**All new strings must use named placeholders** (e.g. `{brandName}`, `{count}`) rather than
positional ones (e.g. `{0}`, `{1}`). Named placeholders improve translation quality by giving
translators meaningful context, and they are required for ICU plural strings (see below).

Use the `Map<String, Any>` overload of `StringTranslator.get` when calling strings with named
placeholders:

```kotlin
stringTranslator.get("my.string.key", mapOf("brandName" to brand.name, "count" to itemCount))
```

### Concatenation & Variables

Do not create strings in code from multiple strings, because this will make content
difficult to translate accurately and flexibly for different languages.

In properties file:

```properties
# BAD
promos.short.dollars_off={0} off
promos.short.and=and
promos.short.free_shipping=free shipping
promos.short.on_asap_items=on ASAP items {1}+
```

In Kotlin code:

```kotlin
// BAD
return stringTranslator.get("promos.short.dollars_off", discountAmount) +
    stringTranslator.get("promos.short.and") +
    stringTranslator.get("promos.short.free_shipping") +
    stringTranslator.get("promos.short.on_asap_items", minimumAmount)
```

The only variables in strings should be values such as names, numbers, currency
amounts, dates, and times.

### Escaping Characters

Single quotes are used as escape characters in strings that are passed through
`MessageFormat`, so you will need to use double single quotes to render a single
single quote character.

```properties
notifications.promo_collection.content=Stock ''til you drop
```

### Pluralization

**All new plural strings must use ICU `MessageFormat` plural syntax.** This is required for
correct pluralization in Polish and other languages with complex plural rules that cannot be
expressed with simple one/many pairs.

Encode the plural logic directly in a single string key using the `{variable, plural, ...}` selector:

```properties
# Number of items in the retailer's cart, e.g. "1 item" / "5 items"
cart.item_count={count, plural, =0 {No items} one {# item} other {# items}}
```

- The `#` token is replaced by the formatted value of the plural variable (`count` here).
- Use `=0 {…}` for an explicit zero form when the phrasing differs from the general `other` case.
- English only needs `one` and `other`; other locales (e.g. Polish) will use additional forms
  (`few`, `many`) supplied by translators.

In Kotlin code, pass the count via a named map:

```kotlin
stringTranslator.get("cart.item_count", mapOf("count" to itemCount))
```

**Do not** create separate `.one` / `.many` / `.zero` keys for new plural strings, and do not
use `StringTranslator#getPluralized` for new work. That pattern exists only for the legacy
strings that have not yet been migrated.

The strings lint (see below) blocks new keys ending in `.one` / `.many` / `.zero` / `.multiple`.
Existing legacy keys are tolerated via a per-bundle baseline at
`<project>/config/<bundle>_legacy_plural_baseline.txt`. When you migrate a baselined key to
ICU format, drop it from `strings_en.properties` and the trunk hook (or
`./scripts/trunk-strings-lint-cli.sh --auto-correct`) will rewrite the baseline for you — just
`git add` the resulting change. Once a bundle's baseline becomes empty the file is deleted
automatically.

**Bazel:** Bazel enforces four strings lint checks
(ordering, structured comments, apostrophes, legacy plural keys) via the
`faire_strings_lint` macro at `//bazel/translations:strings_validation_test.bzl`.
Each `<module>/src/main/resources/BUILD.bazel` that owns a `strings_en.properties`
calls the macro, e.g.:

```python
load("//bazel/translations:strings_validation_test.bzl", "faire_strings_lint")

faire_strings_lint(
    package = "<package>",  # subdirectory containing strings_en.properties
    baselines = [
        "apostrophe",
        "comment",
        "legacy_plural",
    ],  # whichever exist on disk for this module
)
```

The macro infers the module label from `native.package_name()` and constructs the
strings file label and baseline labels automatically. For the rare bundle whose
inputs don't fit those defaults (e.g. `core-localization-api` keeps its
`strings_en.properties` at the resources/ root rather than in a subdirectory), call
the lower-level `strings_validation_test` macro from the same file with explicit
labels.

Both macros also define a `strings_en` filegroup next to the test. Add its label
(e.g. `//<module>/src/main/resources:strings_en`) to
`bazel/translations/all_strings_en.bzl`; CI's strings coverage check fails when a
bundle is missing from that list.

The Bazel runner is read-only: the source tree is sandboxed under `bazel test`,
so when it sees a stale baseline (e.g. a key has been migrated to ICU plural
format but is still listed in `<bundle>_legacy_plural_baseline.txt`) it fails
the test with a clear pointer back to `./scripts/trunk-strings-lint-cli.sh --auto-correct` rather than
silently rewriting the baseline. Baseline rewrites happen in the trunk hook below.

**Local trunk auto-fix (pre-commit / pre-push hook):** the four lint checks are also
wired into the trunk hook as the `faire-strings-lint` linter
(`.trunk/trunk.yaml`, `scripts/trunk-strings-lint-cli.sh`). On `git commit` /
`git push`, the hook runs `./trunk check --fix` which invokes the strings lint
in auto-correct mode against any modified `strings_en.properties`: the ordering
validator sorts keys in place, and the three baseline-aware validators
(apostrophes, structured comments, legacy plural keys) rewrite their baseline
files when an existing baselined entry has been fixed. The hook then re-stages
or auto-commits the modified files. This is the same self-fix engineers get
from `./scripts/trunk-strings-lint-cli.sh --auto-correct`, run automatically. CI does not run
this linter (`.buildkite/scripts/run-trunk-check.sh` excludes `faire-strings-lint`); the Bazel
`strings_validation_test` step is the CI gate.

A repo-wide coverage check at `//bazel/translations:verify_strings_validation_coverage`
fails CI when a new `strings_en.properties` is added to a module's main source
set without a matching `strings_validation_test` wired in that module's
resources `BUILD.bazel`. Run `bazel run //bazel/translations:verify_strings_validation_coverage`
locally to diagnose. This mirrors the established
`//bazel/checks:verify_test_files_have_bazel_targets` pattern for `*Test.kt`
coverage.

**Runtime-only translations:** a bundle can ship its non-English
`strings_<locale>.properties` outside its library jar, so the translation bot's
commits stop rerunning every test that depends on the library. The resources
`BUILD.bazel` excludes `translated_strings_srcs("<package>")` from the
library's resources filegroup and declares a `faire_strings_translations(...)`
target (see `bazel/translations/strings_translations.bzl` and
`backend/backend-orders/src/main/resources/BUILD.bazel`). Code still sees
`strings_en.properties`; non-English locales fall back to English unless the
translations target is on the runtime classpath:

- Every `java_binary` that ships the module must list the translations target in
  `runtime_deps`. `//bazel/translations:verify_runtime_translations_coverage`
  fails CI otherwise; run it with `bazel run` to see which binaries are missing it.
- A test that asserts on translated copy adds the translations target to its
  `runtime_deps`.

### Updating translations

When updating translations, update the translation in our [translation dashboard](https://www.faire.com/admin2/translation-dashboard?tab=strings).

## Dates and times

In general, we should leave date and time formatting to clients when possible.
For the rare dates and times that need to be returned from backend code, use the
`DateFormatter` class to format dates into the short, medium, or long format for a
locale.

(Refer also to the [Date section in Faire's voice and style guide](https://www.notion.so/faire/Faire-s-voice-and-style-guide-6100febc000c4f2e97a8bbc2f4753612))

## Currency amounts

Use the injected `MoneyFormatter` to format a `FaireMoney` amount for display.
`format` uses the current request's locale and falls back to US English outside a
request. When the reader is not the current user, as in emails and background jobs,
call `formatWithLocale` with the reader's `CurrencyLocaleKey`.

```kotlin
val price = moneyOf(5_50L, CurrencyUnit.EUR)
moneyFormatter.format(price) // "5,50 €" for a French-language user in France
moneyFormatter.formatWithLocale(
  CurrencyLocaleKey.getCurrencyLocaleKeyFor(Country.FRA, Language.ENG),
  price,
) // "€5.50"
```

Pass `showCurrencySymbol = false` to drop the symbol, or `showCents` to drop cents:
`ShowCents.NONZERO` drops them only when they are zero, and `ShowCents.NEVER` rounds
to whole units.

## Concatenating strings of non-translatable words

When concatenating strings of non-translatable words, such as the names of brands,
retailers, or people, use the function:

- `stringTranslator.concatenateListWithAnd` for union concatenation (with and), or
- `stringTranslator.concatenateListWithOr` for intersection concatenation (with or).

```kotlin
val concatenatedString = stringTranslator.concatenateListWithAnd(listOf("Jake", "Jeff",
  "Jean")) // In English, this will be "Jake, Jeff, and Jean"
```

The concatenation will follow the rules specified by the
[Unicode CLDR Displaying Lists](http://cldr.unicode.org/translation/lists) standard.
