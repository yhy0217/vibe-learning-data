---
name: localization-string-extraction
description: >
  Migrate string keys from the monolithic core-localization-api strings_en.properties into a
  per-service module. Use when a service wants to own its own string keys so that PRs adding
  strings don't bottleneck core-localization-api and serialize the merge queue.
  Trigger phrases: "extract strings", "migrate strings", "localization split", "move strings to service".
paths:
  - core/core-localization/core-localization-api/src/main/resources/strings_*.properties
metadata:
  id: f3a2c8e1-9b4d-4f17-a6c2-d1e085b3c72a
  version: 4
  product_area: LOCALIZATION
---

# Localization String Extraction Skill

Moves string keys from the monolithic
`core/core-localization/core-localization-api/src/main/resources/strings_en.properties`
into a target service module so that the service owns its own strings.

At runtime, `MergedResourceBundleLoader` discovers every `StringsBundleProvider` registered via
`java.util.ServiceLoader` on the classpath and merges each bundle's `strings_*.properties` files
into a single resource bundle. No caller code changes are needed.

**Each extracted service places its strings under a unique subdirectory** inside
`src/main/resources/<bundle_dir>/strings_*.properties` (e.g. `carts/strings_en.properties`,
`crm_client/strings_en.properties`). The subdirectory gives each bundle a unique classpath path,
so fat `_deploy.jar` builds (via Bazel's `singlejar`) do not drop them via first-wins
deduplication — a bug that caused an earlier extraction attempt to be reverted (#250031).

**This skill is for migrating existing keys.** When _adding_ new copy, load
`localization-strings` Step 4: put the key in the owning service's existing
bundle (or create **one service-root bundle** if none exists). Do not create a
new `StringsBundleProvider` inside a feature submodule, and do not add product
strings to `core-localization-api`.

**Reference implementations**: `carts/src/main/resources/carts/` and the
`CartsStringsBundleProvider` in `carts/src/main/kotlin/com/faire/carts/`.

---

## Step 1: Audit string ownership

Run the audit script to classify all string keys by service ownership. The output JSON is cached
in `.scratchpad/localization-split/audit.json` and only needs to be regenerated if strings have
changed significantly since the last run.

```bash
# Regenerate if needed (takes ~30s)
python3 scripts/localization/audit_string_usages.py \
    --output .scratchpad/localization-split/audit.json
```

Then check how many exclusive keys the target service has:

```bash
python3 scripts/localization/identify_service_strings.py \
    --service <service-name> \
    --audit .scratchpad/localization-split/audit.json
```

The output is divided into:

- **EXCLUSIVE** — keys referenced only in this service's top-level directory; safe to migrate
- **REVIEW** — unreferenced keys grouped by prefix; may be owned by this service but need manual verification
- **SHARED** (with `--show-shared`) — keys used by multiple services; leave in `core-localization-api`

Only migrate EXCLUSIVE keys in this PR. Unreferenced keys can be addressed separately.

---

## Step 2: Dry-run the migration

```bash
python3 scripts/localization/migrate_strings.py \
    --service <service-name> \
    --audit .scratchpad/localization-split/audit.json
```

Review the output to confirm the key count and locale files look correct. No files are written in dry-run mode.

Note: the migration script writes files to `<service>/src/main/resources/`. If it writes
directly to that directory (root), move the generated files into the `<service>/src/main/resources/<bundle_dir>/`
subdirectory after running the script with `--execute` (Step 4). Newer versions of the
script may already place files in the correct subdirectory — check the output.

---

## Step 3: Wire up the build

### 3a. Wire up Bazel resources

Check whether the service has Bazel build files:

```bash
ls <service>/src/main/resources/BUILD.bazel
```

**If `BUILD.bazel` does not exist**, create it:

```python
filegroup(
    name = "<service>_resources",
    srcs = glob(["**/*"]),
    visibility = ["//visibility:public"],  # or restrict to //<service>:__subpackages__
)
```

**If `BUILD.bazel` already exists**, verify its `filegroup` uses `glob(["**/*"])` or a pattern
that covers both the bundle subdirectory (e.g. `<bundle_dir>/strings_*.properties`) and the
`META-INF/services/*` file added in Step 3c. If the glob uses explicit patterns, add
`<bundle_dir>/strings_*.properties` and `META-INF/services/*` to the list.

Then check that `<service>/src/main/kotlin/BUILD.bazel` wires in the resources via `resource_strip_prefix`
and `resources` on the `kt_jvm_library` rule:

```python
kt_jvm_library(
    name = "<service>",
    ...
    resource_strip_prefix = "<service>/src/main/resources",
    resources = ["//<service>/src/main/resources:<service>_resources"],
    ...
)
```

The `resource_strip_prefix` strips `<service>/src/main/resources/` from each resource path,
so files land in the JAR at `<bundle_dir>/strings_en.properties` and `META-INF/services/...`.

### 3b. Add the `StringsBundleProvider` class

Create `<service>/src/main/kotlin/com/faire/<service>/<Service>StringsBundleProvider.kt`:

```kotlin
package com.faire.<service>

import com.faire.localization.StringsBundleProvider

/**
 * Registers the <service>-service strings bundle, backed by
 * `src/main/resources/<bundle_dir>/strings_<locale>.properties`.
 */
class <Service>StringsBundleProvider : StringsBundleProvider {
    override fun bundleResourcePath(): String = "<bundle_dir>/strings"
}
```

The returned value from `bundleResourcePath()` is the classpath-relative prefix of the bundle
files **without** the `.properties` extension and locale suffix. Pick a `<bundle_dir>` that is
unique across the codebase (typically the service's module name, e.g. `carts`, `crm_client`,
`catalogs`, `layout_migrating`). It must match the subdirectory under `src/main/resources/`
where the locale files live.

### 3c. Register the provider with `ServiceLoader`

Create `<service>/src/main/resources/META-INF/services/com.faire.localization.StringsBundleProvider`
containing a single line — the fully qualified name of the provider class:

```text
com.faire.<service>.<Service>StringsBundleProvider
```

This is what `MergedResourceBundleLoader` discovers via `ServiceLoader.load(...)`. Bazel's
`singlejar` concatenates `META-INF/services/*` files by spec, so this registration survives the
fat-JAR merge even when many services register providers.

---

## Step 4: Execute the migration

```bash
python3 scripts/localization/migrate_strings.py \
    --service <service-name> \
    --audit .scratchpad/localization-split/audit.json \
    --execute
```

This script:

1. Moves the EXCLUSIVE keys out of `core-localization-api/src/main/resources/strings_en.properties`
   into the service module
2. Does the same for all translated locale files (`strings_de.properties`, `strings_fr.properties`, etc.)
3. Moves baseline file entries from `core-localization-api/config/strings_en_apostrophe_baseline.txt`
   and `strings_en_comment_baseline.txt` into `<service>/config/` (created if absent)

If the migration script places files directly at `<service>/src/main/resources/strings_*.properties`
(root), move them into the subdirectory `<service>/src/main/resources/<bundle_dir>/` before
committing:

```bash
mkdir -p <service>/src/main/resources/<bundle_dir>
git mv <service>/src/main/resources/strings_*.properties <service>/src/main/resources/<bundle_dir>/
```

---

## Step 5: Verify the build

### Bazel

Build the service library and run the fat-JAR regression test to verify your bundle is not
dropped by `singlejar`. The `kt_jvm_library` target is usually the underscored form of the
module path (e.g. `catalogs_client`, `layout_migrating`, `crm_client`), **not** the dashed
directory name — check the `name = …` field in `<service>/src/main/kotlin/BUILD.bazel`:

```bash
bazel build //<service>/src/main/kotlin:<target_name> --config=remote_cache
bazel test //core/core-localization/core-localization-fat-jar-test/src/test/kotlin/com/faire/localization/fatjar:fat_jar_regression_test --config=remote_cache
```

The regression test in `core/core-localization/core-localization-fat-jar-test/` asserts the ServiceLoader +
subdirectory pattern works end-to-end in a real `_deploy.jar`. It tests a synthetic bundle, not
yours, but a failure indicates the infrastructure is broken — investigate before proceeding.

Common Bazel-specific failures:

| Failure                               | Cause                                                                                  | Fix                                                                                                                             |
| ------------------------------------- | -------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------- |
| Resource not found at runtime in test | `src/main/resources/BUILD.bazel` glob doesn't cover strings files or META-INF/services | Verify `glob(["**/*"])` is used in the filegroup, or add the subdirectory patterns explicitly                                   |
| `kt_jvm_library` missing resources    | `resource_strip_prefix` / `resources` absent from the library rule                     | Add both attributes to `src/main/kotlin/BUILD.bazel` (see Step 3b)                                                              |
| ServiceLoader doesn't discover bundle | META-INF service file missing, wrong path, or wrong FQN                                | Verify the file at `src/main/resources/META-INF/services/com.faire.localization.StringsBundleProvider` contains the correct FQN |

---

## Step 6: Add a localization smoke test

Add a component test in `<service>/src/componentTest/` that verifies migrated keys are resolvable
via the real translator. Use `StringTranslatorModule` (not `NoopStringTranslatorModule`).

```kotlin
@MiskTest(startService = false)
@TagProductArea(ProductArea.<SERVICE>)
internal class StringsPropertiesTest {

    @MiskTestModule
    private val module = object : InstallOnceModule() {
        override fun configure() {
            install(FakeEnvModule())
            install(DefaultSettingsModule())
            install(StringTranslatorModule)
            install(ActionScopedLocaleKeyModule())
            install(TestSessionDataProviderModule())
        }
    }

    @Inject
    private lateinit var translator: ExplicitLocaleStringTranslator

    @Test
    fun `<service> strings are resolvable in English`() {
        assertThat(translator.get(LocaleKey.ENGLISH, "<some.migrated.key>"))
            .isEqualTo("<expected English value>")
    }

    @Test
    fun `<service> strings are localized in French`() {
        val english = translator.get(LocaleKey.ENGLISH, "<some.migrated.key>")
        val french = translator.get(LocaleKey.FRENCH, "<some.migrated.key>")
        assertThat(french).isNotEmpty()
        assertThat(french).isNotEqualTo(english)
    }
}
```

Pick keys that have French translations and no format placeholders for simplicity.

### Running the test

First, add a `BUILD.bazel` entry for the test in the appropriate package directory under
`<service>/src/componentTest/kotlin/com/faire/<service>/`. Use the service-specific component
test macro if one exists (e.g., `kt_jvm_test_carts_component` for the carts service), otherwise
use `kt_jvm_component_test_faire` directly:

```python
load("//bazel/test:kt_jvm_test_faire.bzl", "kt_jvm_component_test_faire")

kt_jvm_component_test_faire(
    name = "strings_properties_test",
    srcs = ["StringsPropertiesTest.kt"],
    associates = [
        "//<service>/src/main/kotlin:<service>",
    ],
    deps = [
        "@maven//:com_squareup_misk_misk_testing",
        "@maven//:jakarta_inject_jakarta_inject_api",
        "@maven//:org_assertj_assertj_core",
        "@maven//:org_jetbrains_kotlin_kotlin_stdlib",
        "@maven//:org_junit_jupiter_junit_jupiter_api",
    ],
)
```

Then run (always use `--local_test_jobs=1` for component tests):

```bash
bazel test //<service>/src/componentTest/kotlin/com/faire/<service>:strings_properties_test \
    --config=remote_cache --local_test_jobs=1
```

---

## Step 7: Commit and submit

Stage all changed files — the new `<service>/src/main/resources/<bundle_dir>/strings_*.properties`,
the provider class, the META-INF service file, `<service>/config/` baseline files,
the component test, and the modified
`core-localization-api/src/main/resources/strings_*.properties` and `config/` baseline files.
Also stage any new or modified `BUILD.bazel` files.

Run the pre-commit hook (lint) before committing:

```bash
./tools/hooks/pre-commit-or-push-hook.sh commit
```

Then commit, and push in a separate command:

```bash
git push -u origin HEAD
```

Open the PR against `main`, following `pr-description-backend`.

---

## Key facts to keep in mind

### The ServiceLoader + subdirectory pattern

- `StringsBundleProvider` (in `core-localization-api`) is a service-loader interface with one
  method: `fun bundleResourcePath(): String`.
- Each module that owns strings registers a provider in
  `META-INF/services/com.faire.localization.StringsBundleProvider`.
- `MergedResourceBundleLoader` uses `ServiceLoader.load(...)` to discover every registered
  provider, then iterates each provider's locale fallback chain:
  `<prefix>.properties` → `<prefix>_en.properties` → `<prefix>_<lang>.properties` → `<prefix>_<lang>_<COUNTRY>.properties`.
- `ClassLoader.getResources` (plural) merges every matching file across JARs — so two modules
  can contribute to the same bundle prefix, but in practice each module owns its own prefix.

### Why subdirectories, not unique filenames

`strings_<service>_en.properties` (unique filename) was considered but rejected: the translation
tooling writes locale files as `strings_<locale>.properties` in the same directory as the source,
which would not produce `strings_<service>_<locale>.properties` output. The subdirectory approach
keeps the filename convention (`strings_<locale>.properties`) while still giving each bundle a
unique classpath path.

### What changes at runtime

- No caller code changes. `stringTranslator.get(key)` resolves against the union of all registered
  bundles, so a key migrated from `core-localization-api` to `<service>` remains resolvable.
- During a partial migration, some keys are in `core-localization-api` at root, and some are in
  per-service subdirectories — both are merged at runtime.

### Locale fallback chain

For a provider with prefix `P`:

1. `P.properties` — default fallback (may not exist for non-root bundles; loader skips missing files)
2. `P_en.properties` — explicit English
3. `P_<lang>.properties` — e.g. `P_de.properties`
4. `P_<lang>_<COUNTRY>.properties` — e.g. `P_en_GB.properties`

### Sort order

`strings_en.properties` must be lexicographically sorted (Java `TreeMap` / Python `sorted()` order).
`migrate_strings.py` writes English files sorted. The strings-lint CLI and
`strings_validation_test` enforce this.

### Translated locale files

Translated files are written by the translation pipeline in original order with new entries
appended. The pipeline writes `strings_<locale>.properties` **in the same directory as the source
`strings_en.properties`**, so a subdirectory source produces subdirectory locale outputs — no
separate tooling configuration is needed.

### Baseline files

`config/strings_en_apostrophe_baseline.txt` and `config/strings_en_comment_baseline.txt` allow
known violations to pass CI. The `migrate_strings.py` script automatically moves relevant entries
from `core-localization-api/config/` to `<service>/config/`.

### Key collision guard

If two services accidentally define the same key, `MergedResourceBundleLoader` will silently
use whichever entry it loads last. Prefer naming keys with a service-specific prefix
(e.g. `cart.*`, `checkout.*`) to avoid collisions. The `post_translations.py` tooling raises an
error on cross-service key collisions at PR time.

### Keys NOT to migrate

- **Shared keys** — referenced from multiple top-level service directories; leave in `core-localization-api`
- **Unreferenced keys** — no literal references found by the audit; may be constructed dynamically;
  leave in `core-localization-api` unless you can confirm ownership
- **`lists.*` and `state_or_province_name.*`** — cross-cutting infrastructure; always stays in `core-localization-api`
