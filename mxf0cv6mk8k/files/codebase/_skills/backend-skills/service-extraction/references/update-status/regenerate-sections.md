# Regenerate auto-generated sections (Step 5 detail)

Read this file when executing Step 5 of [update status](../update-status.md). Replace
content between marker pairs in place; do not touch the markers. Sort entries
alphabetically by name for stable diffs.

## `features`

If `service-root` is `backend`, follow
[`occupancy-is-not-ownership.md`](occupancy-is-not-ownership.md) instead of
adding feature bullets from leftover modules.

Discover all modules under `<service-root>/`:

```text
Glob: <service-root>/**/src/main/**/BUILD.bazel
```

For each match, the module directory is the part of the path before `/src/main/`. Keep each
module directory once, derive the module name from it, and skip `<service-root>` itself.

### Compute a feature key for each module

Apply these transformations in order to the module name:

1. Strip the leading `<service-root>-` prefix if present
   (e.g. `retailers-insider-api` → `insider-api`; `r2r` → `r2r`).
2. Strip exactly one of the following suffixes if present (longest match wins):
   `-migrating-persistence`, `-migrating-settings`, `-migrating-api`,
   `-migrating`, `-persistence`, `-settings`, `-api`, `-client`.
   `-migrating-settings` and `-migrating-api` only match when a feature stem
   precedes them, so `navigation-migrating-api` → `navigation`, while a bare
   `migrating-settings` strips `-settings` and keys as `migrating`.
3. The remaining stem is the **feature key**.

Examples for retailers:

| Module                            | After prefix strip      | After suffix strip | Feature key        |
| --------------------------------- | ----------------------- | ------------------ | ------------------ |
| `retailers-insider`               | `insider`               | `insider`          | `insider`          |
| `retailers-insider-api`           | `insider-api`           | `insider`          | `insider`          |
| `r2r`                             | `r2r` (no prefix)       | `r2r`              | `r2r`              |
| `retailers-migrating-persistence` | `migrating-persistence` | `` (empty)         | _(infrastructure)_ |
| `retailers-client`                | `client`                | `` (empty)         | _(infrastructure)_ |

If the feature key is empty after these steps, the module is **service infrastructure**
— route it to the `service-infrastructure` section instead. Otherwise, group it with
other modules that share the same feature key.

### Emit one bullet per feature group

Sort feature groups alphabetically by feature key. For each group:

1. Determine the **display name** for the feature:

   - Reuse the existing curated display name if the feature was already present
     (Step 4 preservation).
   - Otherwise, derive a sensible default: title-case the feature key with hyphens
     replaced by spaces (e.g. `faire-academy` → `Faire Academy`,
     `upmarket-plus` → `Upmarket Plus`, `r2r` → `R2R`). Treat all-lowercase short
     keys (≤4 chars) as acronyms and uppercase them.

2. Determine the **description**:

   - Reuse the existing curated description if non-placeholder.
   - Otherwise, draft a 1–2 sentence description by:
     1. Reading any `README.md`,
        KDoc on the feature's main public class, persistence entity table
        comments, and `docs = "..."` strings on settings inside the feature's
        modules.
     2. Reading the top 3–5 production classes whose names match the role
        suffixes listed below (`Service`, `Action`, `Manager`, `JobHandler`,
        `EmailSender`, `Consumer`, `Producer`) — **file headers and class KDoc
        only**, not full bodies — to confirm what the feature does.
     3. Synthesizing a 1–2 sentence description that names the feature's
        user-facing purpose (what retailer/brand/etc. behavior it implements).
        Match the tone and length of existing curated entries (e.g. R2R,
        Insider, Faire Academy in `retailers/SERVICE_EXTRACTION.md`).
        Do not enumerate class names, job names, table names, or module names in
        the description — that violates the "Conciseness contract" in the [status playbook](../update-status.md).
        If the feature scope is genuinely unclear after this research, fall back to
        `_TODO: describe feature_` and surface that in `WARNINGS`.

3. Emit:

   ```markdown
   - **<display-name>** — <description>

     _Modules in the service:_ `<m1>`, `<m2>`, `<m3>`.

     <preserved curated sub-paragraphs, one blank line between each>
   ```

   The `_Modules in the service:_` line lists all modules that share this feature
   key, sorted alphabetically, comma-separated, terminated with a period.

### New features → drift report

If a feature was not present in the previous content, list it in the drift report
under `FEATURES: + <display-name>` and surface a `WARNINGS` entry.

**When the description was auto-drafted**, emit:

```text
WARNINGS:
  - New feature `<display-name>` description was auto-drafted from <sources>.
    Verify the description matches your understanding of the feature's scope.
```

List the sources actually used among: `README`,
`class KDoc`, `entity table comments`, `settings docs`, `role-suffix class
headers` (e.g. `README, class KDoc, role-suffix class headers`).

**When the agent fell back to `_TODO: describe feature_`** because the feature
scope was unclear after research, build a **small** sample of notable Kotlin
classes under the feature's modules as starting points for the human author:

1. For each module in the feature group, glob
   `<module-dir>/src/main/kotlin/**/*.kt`.
2. Keep files whose class name (the filename minus `.kt`) ends in one of these
   well-known role suffixes: `Service`, `Action`, `Manager`, `JobHandler`,
   `EmailSender`, `Consumer`, `Producer`. Drop files in `test`, `integrationTest`,
   `componentTest`, and `testFixtures` source roots. Drop `*Module.kt`,
   `*Setting.kt`, and `*Queries.kt` — these tend to be plumbing rather than
   feature signal.
3. Sort alphabetically and take **up to 5** names. Truncate aggressively; the
   goal is "where to start looking", not "comprehensive index".
4. Emit in the `WARNINGS` block as:

   ```text
   WARNINGS:
     - New feature `<display-name>` needs a 1–2 sentence description.
       Starting points: <ClassName1>, <ClassName2>, <ClassName3>.
       Keep the final description terse (no class enumerations).
   ```

The class list is research breadcrumbs for the human, not material to copy into
the doc — see "Conciseness contract" in the [status playbook](../update-status.md).

## `service-infrastructure`

A flat list of modules whose feature key is empty (i.e. the module name is one of
`<service-root>-persistence`, `<service-root>-migrating-persistence`,
`<service-root>-client`, etc., with no feature stem in between).

For each such module, derive a description using the same signal chain as before:

1. **Module README** — If `<module-dir>/README.md` exists and its first non-heading,
   non-quote paragraph is one or two sentences long, use it (trimmed, joined to one
   line). Skip if the paragraph is longer than ~250 characters.
2. **Naming-suffix heuristic** — Use the table below. `<parent>` is the module's
   parent directory name.

   | Suffix                    | Description template                                            |
   | ------------------------- | --------------------------------------------------------------- |
   | `*-migrating-persistence` | Persistence entities for code staged in `<parent>`.             |
   | `*-migrating`             | Staging area for `<parent>` code being moved from the monolith. |
   | `*-persistence`           | Persistence entities and queries for `<parent>`.                |
   | `*-settings`              | Settings (feature flags, configuration) for `<parent>`.         |
   | `*-api`                   | Public API surface for `<parent>`.                              |
   | `*-client`                | Strongly-typed RPC client for `<parent>`.                       |

3. **Last resort** — `_TODO: describe_`. Rare; surface in `WARNINGS`.

Output one bullet per module, sorted alphabetically:

```markdown
- `<module-name>` — <description>
```

## `migrating-entities`

For each base class in `migrating-entity-base-classes`, search for Kotlin classes that
extend it:

```text
Grep pattern: ': <BaseClassName>(\b|\()'
Glob: <service-root>/**/*.kt
```

Output one bullet per concrete entity class, sorted alphabetically, with the file path
in parentheses:

```markdown
- `DbBrandCustomer` (`crm/.../DbBrandCustomer.kt`)
```

## `sot-surfaces`

Find every setting whose name starts with `sot-setting-prefix`:

```text
Grep pattern: <sot-setting-prefix>\w+
Type: kt
```

Deduplicate and sort. Output one bullet per setting name. Do not include file paths;
the setting name is the identity.

## `monolith-residents`

For each path in `monolith-modules`, list the immediate package subdirectories under
`<path>/src/main/kotlin/com/faire/`. Group output by monolith module:

```markdown
**`backend/backend-brand-crm`**

- `com.faire.brand.crm.<package1>`
- `com.faire.brand.crm.<package2>`
```

Sort modules and packages alphabetically.
