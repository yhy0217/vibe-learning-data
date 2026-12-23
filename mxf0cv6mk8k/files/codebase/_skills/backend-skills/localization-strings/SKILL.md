---
name: localization-strings
description: >
  Guide for writing user-facing localized strings in the backend, including named placeholders,
  ICU plural syntax, translator comments, and where to place keys. Use when adding or reviewing
  any user-facing string — including strings that vary by quantity (plural) and fixed strings
  with named placeholders. The legacy .zero/.one/.many suffix pattern and getPluralized() are
  for existing strings only.
  Trigger phrases: "plural string", "pluralize", "pluralization", "ICU plural", "CLDR plural",
    "plural localization", "getPluralized", "plural message", "localized count", "singular plural",
    "number of items", "show a count", "count in a string", "item count", "strings_en", "localize",
    "add a string", "localized string", "stringTranslator", "user-facing string", "translation",
    "StringsBundleProvider", "where to put strings", "strings bundle".
paths:
  - "**/strings_en.properties"
  - "**/*StringsBundleProvider.kt"
  - "**/META-INF/services/com.faire.localization.StringsBundleProvider"
metadata:
  id: b1d4e7f2-3c5a-4d89-b2f1-9e0c6a8b3d74
  version: 5
  product_area: LOCALIZATION
---

# Localization Plural Strings (ICU / CLDR Standard)

This skill applies to **all new user-facing strings** in the backend, not just plural ones:

- All new strings must use **named placeholders** (`{brandName}`, `{count}`) — not positional
  ones (`{0}`, `{1}`). Pass them via `stringTranslator.get(key, mapOf("name" to value))`.
- All new strings that vary by quantity must use **ICU plural syntax** in a single key.
- The legacy `.zero`/`.one`/`.many` suffix pattern and `getPluralized()` are for existing
  strings only — do not use them for new work.

ICU plural is required because languages like Polish have plural rules that simple one/many pairs cannot express.

---

## Step 1: Write the ICU plural string in `strings_en.properties`

Encode the plural logic in a **single key** using the `{variable, plural, ...}` selector.
Use **named placeholders** — positional placeholders (`{0}`, `{1}`) are not allowed in new strings.

### Syntax

```text
{variableName, plural, =0 {…} one {# …} other {# …}}
```

- `variableName` — the name from the `Map<String, Any>` you pass at the call site
- `=0`, `=1` — **exact-value matches** (take priority over category rules)
- `one`, `other`, `few`, `many` — CLDR category keywords
- `#` — replaced by the formatted value of `variableName`

### Pattern: simple count

```properties
# {"description": "Number of items in the retailer's cart, e.g. '1 item' or '5 items'"}
cart.item_count={count, plural, =0 {No items} one {# item} other {# items}}
```

```kotlin
stringTranslator.get("cart.item_count", mapOf("count" to itemCount))
```

### Pattern: count with additional named args

Mix the plural selector with other named placeholders freely:

```properties
# {"description": "Backorder message showing item count and resolution date; {date} is a formatted date string e.g. 'March 15'"}
backordered.message={count, plural, =0 {No items backordered} one {# item backordered until {date}} other {# items backordered until {date}}}
```

```kotlin
stringTranslator.get(
    "backordered.message",
    mapOf("count" to backorderedCount, "date" to estimatedDate),
)
```

### Pattern: wording change without displaying the number

When the string changes phrasing based on count but doesn't show the numeral, use the
plural selector for selection only:

```properties
# {"description": "Link text that changes between singular and plural depending on item count"}
alert_banners.items_to_review.link={count, plural, one {Review Item} other {Review Items}}
```

```kotlin
stringTranslator.get(
    "alert_banners.items_to_review.link",
    mapOf("count" to itemCount),
)
```

---

## Step 3: Add a structured translator comment

Each key in `strings_en.properties` must have a JSON comment on the line immediately above it.
For plural strings, describe what the count variable represents and list any additional named args.

```properties
# {"description": "Number of saved items, e.g. '1 saved item' / '3 saved items'. {count} drives plural selection."}
bookmarks.count={count, plural, one {# saved item} other {# saved items}}
```

Requirements enforced by strings lint (`scripts/trunk-strings-lint-cli.sh` and
`strings_validation_test`):

- JSON comment with at minimum a `"description"` field on the line above each key
- Keys in lexicographic order within the file
- No straight apostrophes (`'`) in string values — use curly apostrophes (`\u2019`) instead.
  Do **not** use the `''` (doubled straight apostrophe) MessageFormat escape: a separate lint
  rule (`strings-lint.apostrophes.straight-apostrophe`) flags `''` as a straight-apostrophe
  violation and requires adding the key to `strings_en_apostrophe_baseline.txt`. Using `\u2019`
  avoids the baseline entirely.

### `"placeholders"` rule for ICU strings

**Omit `"placeholders"` entirely for all ICU-format strings.** ICU strings use named parameters
(`{count}`, `{brandName}`) that are self-documenting; the `"placeholders"` type array adds no
value and causes `resourcesCommentsVerification` to fail when an unrecognised type (like
`"count"`) is listed. Describe all parameters in the `"description"` prose instead.

```properties
# Correct — count-only
# {"description": "Number of saved items. {count} drives plural selection."}
bookmarks.count={count, plural, one {# saved item} other {# saved items}}

# Correct — count + extra named arg
# {"description": "Countdown title. {count} drives plural selection; {marketName} is the Faire Market event name."}
event.countdown={count, plural, one {# day until {marketName}} other {# days until {marketName}}}
```

The `"placeholders"` array is for **legacy positional strings** (`{0}`, `{1}`) only, where the
type label helps translators understand what each positional slot contains. Do not carry it
forward when migrating such strings to ICU.

---

## Step 4: Add the key to the existing owning-service bundle

A service's strings live with its code. Put new keys in the **narrowest existing
bundle of the owning service or shared library**. Do not invent a new
`strings_en.properties` / `StringsBundleProvider` for a feature submodule, and
do not add product copy to `core-localization-api`.

### Never do this

- **Do not add new product strings to**
  `core/core-localization/core-localization-api/src/main/resources/strings_en.properties`.
  That file is framework-only (`lists.*`, `common.displayable_*`). Mike Boos,
  #backend, May 5: "Please do not add any new strings here, instead find a more
  specific strings bundle."
- **Do not create a new bundle in a feature submodule** (`retailers-requirements`,
  `catalogs-products`, …) when the parent service is the owner. Search the
  service root first. Existing feature bundles (`retailers-faire-academy`,
  `*-migrating`, `*-client`) are only for strings that already live there or
  that out-of-service consumers need.

### Where the key goes

1. **Used by one service** → that service's existing bundle
   (`<service>/src/main/resources/<service>/strings_en.properties`, e.g.
   `catalogs/src/main/resources/catalogs/`, `payments/src/main/resources/payments/`,
   `retailers/src/main/resources/retailers/`).
2. **Used by multiple services** → the shared `core-*` (or other shared) library
   those consumers already depend on.
3. **Used by an extracted service and the monolith** → the service bundle or its
   `*-client` / `*-migrating` module that both depend on. Example: shop-integration
   service-only strings go in the service; client-consumer strings go in
   `shop-integration-common`.
4. **Owning service has no bundle yet** → create **one service-root bundle**, not
   a per-submodule file. Add
   `<service>/src/main/resources/<service>/strings_en.properties` plus a
   `*StringsBundleProvider` registered via `META-INF/services`. Follow
   `catalogs/src/main/resources/catalogs/` and the
   `localization-string-extraction` skill. Leftover `backend-<service>` bundles
   are not the home for code that only runs in the extracted service — those
   strings are not on the extracted service classpath.

See `core/core-localization/core-localization-api/README.md` ("Where to put new
strings") and the design doc _Distribute Localization Strings into Per-Service
Modules_.

**Sort order**: keys must appear in lexicographic order. The strings-lint CLI
(`--auto-correct`) and `strings_validation_test` enforce this.

---

## Step 5: Verify — fast lint first

Do NOT use a full-module test target to discover lint failures. Run the strings-lint CLI first — it executes the
exact same four validators (ordering, comments, apostrophes, legacy plurals) as
`strings_validation_test`, but per-file and in seconds:

```bash
./scripts/trunk-strings-lint-cli.sh --auto-correct \
  --input path/to/strings_en.properties \
  --report sarif:/tmp/strings-lint.sarif
```

- `--auto-correct` sorts keys in place and updates stale baseline entries; anything it cannot
  fix (missing `{"description"}` comment, straight apostrophes in new keys) is printed to
  stderr with a non-zero exit — fix those and re-run the CLI.
- The first invocation builds a small Bazel CLI jar; subsequent runs use a cached binary.

Only once the lint CLI exits 0, run the module's final verification:

```bash
bazel test //core/core-localization/core-localization-api/src/main/resources:strings_validation_test
```

For a service-owned strings file:

```bash
bazel test //<service>/src/main/resources:strings_validation_test
```

---

## Legacy pattern — existing strings only

The three-form suffix pattern and `getPluralized()` exist for strings written before ICU plural
syntax was adopted. **Do not use these for new work.**

### How the legacy pattern works

Three separate keys share a common prefix:

| Suffix  | When selected                          |
| ------- | -------------------------------------- |
| `.zero` | `allowZero = true` and `quantity == 0` |
| `.one`  | `quantity == 1`                        |
| `.many` | `quantity >= 2`                        |

`getPluralized` enforces `require(allowZero || quantity > 0)` — passing `quantity == 0` with
`allowZero = false` throws at runtime. Zero is only valid when `allowZero = true` and a `.zero`
key exists.

**Note on `.multiple`**: You may see a `.multiple` suffix in some legacy alert banner strings
(e.g. `alert_banner.*.title.multiple`). This is not a `getPluralized()` form — it is a
hand-rolled convention for "X and Y others" patterns, called directly via `stringTranslator.get()`.
It is not part of the pluralization API and should not be used in new work.

**Critical**: `getPluralized()` injects `quantity` as the first arg **only in `.many`**, so
argument indices differ between forms:

| Form    | `{0}` means       | `{1}` means     |
| ------- | ----------------- | --------------- |
| `.zero` | `formatArgs[0]`   | `formatArgs[1]` |
| `.one`  | `formatArgs[0]`   | `formatArgs[1]` |
| `.many` | `quantity` (auto) | `formatArgs[0]` |

```properties
# Legacy example — do not write new strings this way
backordered.zero=No items backordered
backordered.one=1 item backordered until {0}
backordered.many={0} items backordered until {1}
```

```kotlin
// Legacy call — do not use for new work
stringTranslator.getPluralized(
    localeKey = localeKey,
    keyPrefix = "backordered",
    allowZero = true,
    quantity = backorderedCount,
    estimatedDate,
)
```

---

## Common pitfalls

| Mistake                                           | Fix                                                                                                                                                                                                                    |
| ------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Adding a new string to `core-localization-api`    | Put it in the owning service or shared `core-*` bundle. That central file is framework-only.                                                                                                                           |
| Creating a new submodule `strings_en.properties`  | Add the key to the parent service's existing bundle (or create **one** service-root bundle if none exists). Do not invent `retailers-requirements`-style files.                                                        |
| Using positional `{0}` in a new string            | Use a named placeholder like `{count}` instead                                                                                                                                                                         |
| Forgetting `#` inside the plural sub-message      | `#` renders the count; without it the number won't appear                                                                                                                                                              |
| Relying only on `one` and `other` for all locales | English only needs those two — translators add `few`/`many` for other locales                                                                                                                                          |
| Using `=0 {}` but French renders it as singular   | Expected — French plural rules treat 0 as singular (`one`); the `=0` exact match overrides this                                                                                                                        |
| Calling `getPluralized()` for a new string        | Use `stringTranslator.get(key, mapOf("count" to n))` with ICU syntax in the properties file                                                                                                                            |
| Omitting the `{"description":"…"}` comment        | Caught by `scripts/trunk-strings-lint-cli.sh` (and by `strings_validation_test` in CI) — add the JSON comment and re-run the lint CLI                                                                                  |
| Using `"placeholders"` in an ICU string           | Omit `"placeholders"` entirely for ICU strings — describe named params in `"description"` prose. Including types like `"count"` causes `resourcesCommentsVerification` to fail: `Placeholder type 'count' is invalid`. |
| Using `''` (doubled apostrophe) in an ICU string  | Use `\u2019` (curly apostrophe) instead. `''` triggers `strings-lint.apostrophes.straight-apostrophe` and requires a baseline entry.                                                                                   |
