---
name: fix-bazel
description: >
  Diagnose and fix Bazel build failures when BUILD.bazel files already exist.
  Use when bazel build/test commands fail, proto compilation errors occur, version mismatches
  arise, or dependency errors appear in an existing Bazel setup.
  Provides systematic fix strategies for common Bazel issues.
  Do NOT use this skill to onboard a new service to Bazel from scratch — use add-bazel-build-files
  instead.
paths:
  - "**"
metadata:
  id: c70dbf38-0032-4c67-8d8f-408f752be330
  version: 8
  product_area: CI_CD
---

# Fix Bazel Build Skill

## When This Skill Activates

Bazel errors cascade in non-obvious ways — a single missing dep often requires updates in
multiple places (`wire_kotlin_compile`, `kt_jvm_library`, and combined targets), so systematic
diagnosis via this skill is more reliable than ad-hoc fixes.

Use this skill when:

1. Bazel build commands fail
2. User explicitly asks to fix Bazel build issues
3. Proto-related compilation errors in Bazel
4. Version mismatch errors between `MODULE.bazel` and `maven_install.json`
5. A Bazel migration or onboarding build fails after BUILD.bazel files already exist

If a service has no BUILD.bazel files yet, use `add-bazel-build-files` instead of this skill.

## Workflow with Retry Logic

### Step 1: Initial Build Test

Run the build command for the target project:

```bash
bazel build //{project}/...
```

Common projects: `search`, `release-tool`, `core`, `retailers`, etc.

### Step 2: Analyze and Categorize Error

If build fails, analyze the error output and categorize:

| Error Pattern                                                                                                         | Category                | Fix Strategy                                                                                                                                                                                                                                          |
| --------------------------------------------------------------------------------------------------------------------- | ----------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| "unresolved reference 'Db*Table'" where `*` is any table name                                                         | YAWN_MIGRATION          | Add KSP plugin configuration                                                                                                                                                                                                                          |
| "cannot access ... it is internal"                                                                                    | KOTLIN_VISIBILITY       | Use `associates` instead of `deps`                                                                                                                                                                                                                    |
| "Included N no-ide targets as dependencies" / associates a `_*_impl` or `_*_inner` label                              | NO_IDE_CLASSPATH        | Associate the public test name or extract a helper library                                                                                                                                                                                            |
| "unable to find \*.proto"                                                                                             | PROTO_MISSING_DEP       | Add proto dependency to wire_kotlin_compile                                                                                                                                                                                                           |
| "unresolved reference" for proto class                                                                                | PROTO_JAR_MISSING       | Add \_jar dependency to kt_jvm_library                                                                                                                                                                                                                |
| "unresolved reference" in packages the change didn't touch, after a dep was removed from a shared testFixtures target | TRANSITIVE_DEP_REMOVED  | Restore the dep on the shared testFixtures target; add it to each package only if the shared target must not carry it                                                                                                                                 |
| "unresolved reference" for Kotlin class                                                                               | MISSING_DEPENDENCY      | Add dependency to BUILD.bazel                                                                                                                                                                                                                         |
| Version/API signature mismatch                                                                                        | VERSION_MISMATCH        | Update MODULE.bazel, repin dependencies                                                                                                                                                                                                               |
| "no such target … referenced by '//backend/bazel:detekt_type_resolution.…'"                                           | DETEKT_AGGREGATES       | Fix the `*_detekt_test` call in the named package; see section 7                                                                                                                                                                                      |
| "auto_expand_groups (N) cannot exceed number of test files (M)"                                                       | AUTO_EXPAND_COUNT       | Rebase first if a sibling PR removed a file. Any value up to M passes, but M puts each class in its own shard, so no injector is shared: for a small package use `auto_expand = False` (not `auto_expand_groups = 1`), otherwise a value well below M |
| "Dependency linter violation … disallowed cross-service / api dependencies"                                           | DEPENDENCY_LINTER       | Depend on the non-migrating target that exports the type, or add a `tools/dependency_linter/config.bzl` `EXCLUSIONS` entry with its reason                                                                                                            |
| "component and integration test Kotlin sources live in a subdirectory of their Bazel package"                         | TEST_SOURCE_GRANULARITY | Add a `BUILD.bazel` with package-local `srcs` in that directory; a parent `glob(["**/*.kt"])` does not count                                                                                                                                          |

### Step 3: Apply Fix (with Retry)

**RETRY LIMITS:** Maximum **3 attempts** total per build command. Each attempt includes:

1. Identify the failing subproject from the error.
2. Apply the appropriate fix based on category.
3. Test the subproject build.
4. Test the full build if the subproject passes.

Abort and report if 3 attempts are exhausted without success.

**Fix Loop:**

```text
for attempt in 1..3:
    1. Identify failing subproject from error
    2. Apply appropriate fix based on category
    3. Test subproject: bazel build //path/to/subproject/...
       If it fails, continue to the next attempt
    4. Test full build: bazel build //project/...
       If it fails, continue to the next attempt
    5. If full build passes, stop

After 3 attempts without the full build passing:
    Report failure with details and recommend manual intervention
```

### Step 4: Commit and Report

If fixes applied successfully:

1. Commit changes with descriptive message
2. Push to branch
3. Create PR if requested

## Fix Strategies by Category

### 1. VERSION_MISMATCH: Declared vs Resolved Maven Versions

**Symptoms:**

- "class was compiled with an incompatible version of Kotlin"
- API signature mismatches (e.g., "none of the following candidates is applicable")
- Type parameter count mismatches

**Diagnosis:**

1. Compare the artifact version in `MODULE.bazel` with the resolved version in `maven_install.json`

**Fix Process:**

1. Update the version in `MODULE.bazel`
2. Run `REPIN=1 bazel run @maven//:pin` to regenerate `maven_install.json`
3. Rebuild to verify

**Common version mismatches:** Misk, Gson, OkHttp, Wire/protobuf. These artifacts are
frequent sources of mismatch because they are declared in multiple places — verify both
the `maven_install.json` resolved version and any `override_target` entries in
`MODULE.bazel` match.

### 2. PROTO_MISSING_DEP / PROTO_JAR_MISSING: Missing Proto Rules

**Symptoms:**

- "unable to find \*.proto" during wire compilation
- "unresolved reference" for proto-generated classes (e.g., WebClientSize, PromotedType)

**Diagnosis:**

1. Find the proto file: `find protos -name "missing_proto.proto"`
2. Find the Bazel target: `grep -r "missing_proto" protos/*/BUILD.bazel`
3. Check imports in the failing proto file

**Fix Process:**

1. Add dependency to `wire_kotlin_compile` rule (for proto compilation)
2. Add `_jar` dependency to `kt_jvm_library` rule (for Kotlin compilation)
3. Search for combined targets that aggregate proto deps:

   ```bash
   grep -E "com_faire_proto_data|wire_kotlin_compile" path/to/BUILD.bazel
   ```

   If a combined target like `com_faire_proto_data` exists in the same package, add the dep
   there too, since it re-exports protos to downstream consumers.

**Example:**

```python
# In wire_kotlin_compile deps:
"//protos/src/main/proto/faire/layout:faire_layout_server_color",

# In kt_jvm_library deps:
"//protos/src/main/proto/faire/layout:faire_layout_server_color_jar",
```

### 3. MISSING_DEPENDENCY: Missing Kotlin/Java Dependencies

Not for DEPENDENCY_LINTER: there the direct dep is the cause. Nor for TRANSITIVE_DEP_REMOVED: when
packages the change didn't touch fail together after a shared testFixtures target lost a dep, restore
that dep instead of adding it to each package. Reproduce linter failures locally with
`bazel build --config=deplint //<service>/...`.

**Symptoms:**

- "unresolved reference" for Kotlin/Java classes
- Missing imports during compilation

**Diagnosis:**

1. Find where the missing class is defined: `grep -r "class MissingClass" --include="*.kt"`
2. Find Bazel target: Check the BUILD.bazel in that directory
3. Verify dependency is not in the failing BUILD.bazel deps list

**Fix Process:**

1. Add the missing target to the `deps` list
2. Module path to Bazel mapping: `core/core-foo` → `//core/core-foo/src/main/kotlin:core_foo`

### 4. YAWN_MIGRATION: Missing KSP Processor

**Symptoms:**

- "unresolved reference 'Db*Table'" errors, where `*` is any table name
- Code using `createYawnCriteria(DbEntityTable)` without table generation

**Fix Process:**

Add KSP plugin to BUILD.bazel:

```python
load("@rules_kotlin//kotlin:core.bzl", "kt_ksp_plugin")

kt_ksp_plugin(
    name = "yawn-processor",
    deps = [
        "//core/core-ksp/src/main/kotlin:core_ksp",
        "//yawn/yawn-api/src/main/kotlin:yawn_api",
        "//yawn/yawn-processor/src/main/kotlin:yawn_processor",
        "@maven//:com_squareup_kotlinpoet_jvm",
        "@maven//:com_squareup_kotlinpoet_ksp",
        "@maven//:javax_persistence_javax_persistence_api",
    ],
)

kt_jvm_library(
    name = "target_name",
    plugins = [":yawn-processor"],
    # ... rest of config
)
```

### 5. KOTLIN_VISIBILITY: Internal Access from Test Source Sets

**Symptoms:**

- "cannot access 'ClassName': it is internal in 'module'"
- Test source sets (testFixtures, integrationTest) accessing main internals

**Fix Process:**

Change `deps` to `associates` in test BUILD.bazel:

```python
kt_jvm_library(
    name = "test_target",
    # Change from deps to associates for internal access:
    associates = ["//path/to/main/source:target"],
    deps = [
        # Keep other dependencies here
    ],
)
```

### 6. NO_IDE_CLASSPATH: Associates a `no-ide` plumbing target

**Symptoms:**

- Detekt/Checks fails `//bazel/checks:verify_no_ide_classpath_dependencies`
- IntelliJ sync: "Included N no-ide targets as dependencies: //pkg:\_foo_inner_impl"
- BUILD associates/deps reference `:_foo_test_impl`, `:_foo_test_inner`, or similar

**Fix Process:**

1. Replace the `_*_impl` / plumbing label with the **public** test target name (same package,
   without the leading underscore and `_impl` / `_inner` suffix). Public wrappers forward
   `JavaInfo`/`KtJvmInfo`, so `internal` access still works.
2. Or extract shared helpers into a `testonly` `kt_jvm_library` and associate that instead of
   another test target.
3. Confirm with:
   `bazel run //bazel/checks:verify_no_ide_classpath_dependencies -- --directory=<service>`

```python
# BAD — _impl is tagged no-ide; fails CI and IntelliJ sync
associates = ["//search/.../inference/models:_inference_service_product_search_test_impl"]

# GOOD — public test target
associates = ["//search/.../inference/models:inference_service_product_search_test"]
```

### 7. DETEKT_AGGREGATES: a package does not export what the type-resolution aggregate expects

The `@detekt_aggregates` repository rule derives one `//backend/bazel:detekt_type_resolution.*`
target per baseline from every backend `*_detekt_test` call, so there is no generated file to
regenerate. When analysis reports a missing `:backend_detekt_srcs`, `:backend_detekt_tr_classpath`
or `:backend_detekt_tr_friends` target, the `*_detekt_test` call in that package failed to emit
it: read the traceback for the package's own `BUILD.bazel` and fix that call (for example a missing
`main_kt_jvm_library`). Run `python3 scripts/detekt/generate_detekt_aggregates.py
--directory=backend --output-dir=/tmp/detekt-aggregates` to see what the rule generates.

## Diagnostic Commands

```bash
# Run a specific target build
bazel build //target/path:target_name

# Run a wildcard build for a project
bazel build //search/...
bazel build //release-tool/...

# Check available targets in a package
bazel query //module/...

# Find proto file location
find protos -name "*.proto" | xargs grep -l "MessageName"

# Find Bazel target for a proto
grep -r "proto_name" protos/*/BUILD.bazel

# Repin Maven dependencies after MODULE.bazel changes
REPIN=1 bazel run @maven//:pin
```

## Key Files

- `MODULE.bazel` - External Maven dependency versions (source of truth)
- `maven_install.json` - Resolved Maven dependency lock file
- `BUILD.bazel` files - Target definitions and dependencies
- `styleguide/bazel.md` - BUILD.bazel conventions for visibility, rule selection, naming, globs, and dependency
  sorting

## Common Proto Import to Bazel Dep Mappings

| Proto Import                               | Bazel Dep                                                                                |
| ------------------------------------------ | ---------------------------------------------------------------------------------------- |
| `faire/money/money.proto`                  | `//protos/src/main/proto/faire/money:faire_money_money`                                  |
| `faire/payments.proto`                     | `//protos/src/main/proto/faire/payments/core_payments:faire_payments`                    |
| `faire/email_renderer/common/common.proto` | `//protos/src/main/proto/faire/email_renderer/common:faire_email_renderer_common_common` |
| `faire/layout/responsive_primitives.proto` | `//protos/src/main/proto/faire/layout:faire_layout_responsive_primitives`                |
| `faire/layout/server_color.proto`          | `//protos/src/main/proto/faire/layout:faire_layout_server_color`                         |
| `faire/layout/web_client_size.proto`       | `//protos/protos-core-web-client-size/src/main/proto:faire_layout_web_client_size`       |
| `faire/products/promoted_type.proto`       | `//protos/protos-core-promoted-type/src/main/proto:faire_products_promoted_type`         |

## Anti-Patterns to Avoid

### 1. Don't modify source code (.kt, .java files) to fix Bazel builds

```text
❌ BAD:  Change Kotlin code to work around missing dependency
✅ GOOD: Add the correct dependency to BUILD.bazel
```

**Why:** Bazel build issues are configuration issues, not code issues

### 2. Don't guess dependency versions

```text
❌ BAD:  Pick a random version for MODULE.bazel
✅ GOOD: Check MODULE.bazel and maven_install.json for the correct version
```

**Why:** Version mismatches cause subtle and hard-to-debug issues

### 3. Don't forget to add both wire_kotlin_compile AND kt_jvm_library deps for protos

```text
❌ BAD:  Only add dep to wire_kotlin_compile
✅ GOOD: Add to wire_kotlin_compile AND corresponding _jar to kt_jvm_library
```

**Why:** Proto compilation and Kotlin compilation are separate phases

### 4. Don't forget to repin after MODULE.bazel changes

```text
❌ BAD:  Update MODULE.bazel, then run build
✅ GOOD: Update MODULE.bazel, run REPIN=1 bazel run @maven//:pin, then build
```

**Why:** maven_install.json must be regenerated to pick up changes

### 5. Don't run broad builds without specific projects

```text
❌ BAD:  bazel build //... (builds the entire repository)
✅ GOOD: bazel build //search/... (builds one top-level project such as search, release-tool, core, or retailers)
```

**Why:** Building everything is extremely slow

## Failure Reporting

If build still fails after 3 attempts, report:

```markdown
## Bazel Build Fix - Manual Intervention Required

**Project:** //project/...
**Attempts:** 3/3 exhausted

**Last Error:**
[error output]

**Fixes Attempted:**

1. [description of fix 1]
2. [description of fix 2]
3. [description of fix 3]

**Recommended Next Steps:**

- Review error output manually
- Check for complex dependency conflicts
- Consider if source code changes are needed
```

## Success Criteria

You have successfully used this skill when:

- [ ] Build command executed and error analyzed
- [ ] Error categorized using the error pattern table
- [ ] Appropriate fix strategy applied
- [ ] Subproject build tested before full build
- [ ] Full build passes after fixes
- [ ] Changes committed with descriptive message
- [ ] PR created if requested

## Best Practices

1. **Always repin after MODULE.bazel changes:** `REPIN=1 bazel run @maven//:pin`
2. **Keep MODULE.bazel and maven_install.json in sync:** repin after version edits
3. **Keep deps alphabetically sorted** in BUILD.bazel files
4. **Build incrementally:** Test specific subproject before full build
5. **Check for cascading issues:** One fix may reveal additional missing deps

## Remember

This skill exists because:

- Version mismatches between `MODULE.bazel` and `maven_install.json` cause hard-to-debug issues
- Systematic diagnosis is more effective than ad-hoc fixes

**Evidence before assertions:** Actually run the build. Don't assume fixes are correct without verification.
