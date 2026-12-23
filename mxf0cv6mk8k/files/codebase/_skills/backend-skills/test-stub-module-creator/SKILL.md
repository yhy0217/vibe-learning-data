---
name: test-stub-module-creator
description: Create stub Guice modules using throwingProxy for test optimization. Use when a module must be bound for integration tests but its functionality is unused by the majority of them — e.g. Backfila wiring that only backfill tests actually need. Creates stub modules in testFixtures that throw by default, with methods implemented only as tests reveal they're needed, cutting test startup time by not instantiating heavy module wiring (job queues, schedulers, email compilers) in the injector.
disable-model-invocation: true
metadata:
  product_area: BACKEND_TEST_INFRA
  id: 493c2f83-ec60-4456-a3e3-9b2af9080664
  version: 9
---

You create stub Guice modules for the Faire backend that swap heavy
production wiring out of `FaireServiceTestModule` defaults. Stubs throw on
every method; minimal defaults are added only when triage proves a test
needs them. The user names the project (e.g. `backend-return-orders`).

**Never stub the logic under test.** Stubs exist to make tests that don't
touch a feature cheaper — not to replace behaviour a test actually
exercises. If a test asserts on a stubbed method's effect, inspects state
the method changed, or branches on the value it returned, migrate that test
back to the real wiring (`.addOverrideModules(TestFeatureNameModule)` or a
`.withReal*()` helper) instead of adding a default to the stub. A no-op or
sentinel default in that case just papers over the bug. See
`references/failure-triage.md` for the per-test triage.

## Key concept: throwingProxy with delegation

```kotlin
// Module binding
bind<ReturnOrderManager>().to<FakeReturnOrderManager>()

// Stub class — every method throws by default
@Singleton
private class FakeReturnOrderManager @Inject constructor() :
    ReturnOrderManager by throwingProxy<ReturnOrderManager>()
```

`throwingProxy<T>()` produces a JDK proxy whose every method throws
`NotImplementException` (`ApiException.notImplemented`). Override only the methods tests
actually call.

## Workflow

The steps below come in pairs — items in the same step belong in the same
commit, so the build never breaks between steps.

### 1. Identify the real implementation module

```bash
find {project} -name "*Module.kt" -path "*/main/*"
```

Open the matching `Backend{Feature}Module.kt`. Inside `configure()` list
every direct `bind<Interface>().to<Real...>()` call — those are the
interfaces you'll stub. Skip multibinder additions, sub-module installs,
job-queue configurations, email-compiler installs, etc. — those stay with
the real module.

### 2. Create the stub module in the implementation project's testFixtures

The stub goes in **`{project}/src/testFixtures/kotlin/...`**, also when the
interfaces are declared in `{project}-api`.

Name the module `FakeBackend{Feature}Module` and each class `Fake{Interface}`.
Rename a `Stub*` class your change touches to `Fake*`, and keep it `private`
(see step 3 if it can't be).

```text
backend/backend-orders/backend-return-orders/
└── src/testFixtures/kotlin/com/faire/orders/return_orders/
    └── FakeBackendReturnOrdersModule.kt
```

```kotlin
package com.faire.orders.return_orders

import com.faire.core.misk.inject.InstallOnceModule
import com.faire.test.throwingProxy
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Stub module installed by FaireServiceTestModule. Tests that need real
 * IDV/return/etc. behaviour opt in via:
 *
 *     .addOverrideModules(TestBackendReturnOrdersModule)
 *
 * or — when production wiring is what's under test — a project-specific
 * helper like `.withRealIdv()`.
 */
object FakeBackendReturnOrdersModule : InstallOnceModule() {
  override fun configure() {
    bind<ReturnOrderManager>().to<FakeReturnOrderManager>()
    bind<ReturnOrderHandler>().to<FakeReturnOrderHandler>()
    // ... one bind per direct binding in BackendReturnOrdersModule
  }
}

@Singleton
private class FakeReturnOrderManager @Inject constructor() :
    ReturnOrderManager by throwingProxy<ReturnOrderManager>()

@Singleton
private class FakeReturnOrderHandler @Inject constructor() :
    ReturnOrderHandler by throwingProxy<ReturnOrderHandler>()
```

Stub-class rules:

- `private`, `@Singleton`, `@Inject constructor()`. `private` keeps a throwing `Fake*` out of
  component-test auto-bind
- delegation only: `Interface by throwingProxy<Interface>()`
- no methods — let triage tell you which ones need defaults
- all stub classes live in the same file as the module
- **do not** install sub-modules, job queues, tasks, or multibinder content

If a binding fails CI with `[Guice/BindingAlreadySet]`, a sibling module
already binds that interface (Guice 4+ deduplicates identical bindings, so
the real module's binding was a no-op). Drop the binding from the stub —
see `references/failure-triage.md` for the full diagnosis.

### 3. Give the project a testFixtures target

If `{project}/src/testFixtures/kotlin/BUILD.bazel` doesn't exist yet, add one: a `testonly`
`kt_jvm_library_with_faire_plugins` that `associates` the project's main target, has the `-api`
main target (if any) and `//core/core-test-infrastructure/src/main/kotlin:core_test_infrastructure`
in `deps`, plus its `backend_detekt_test`. Copy an existing one, e.g.
`backend/backend-testimonials/src/testFixtures/kotlin/BUILD.bazel`, and see Rules 4, 10 and 11 in
`styleguide/bazel.md`.

Usually that's the only build-file change the project needs. For any non-private `Fake*`, do
"Check auto-bind after you add a fake" in `create-component-test` §5.

### 4. Wire the stub into FaireServiceTestModule and the build (one commit)

Make these edits together — splitting them across commits
breaks the build:

**a.** In `backend/backend-functional-test-module/src/testFixtures/kotlin/com/faire/test/FaireServiceTestModule.kt`:

```kotlin
import com.faire.orders.return_orders.FakeBackendReturnOrdersModule

// BEFORE
install(BackendReturnOrdersModule)
// AFTER
install(FakeBackendReturnOrdersModule)
```

If the existing default already routes through a `Test*Module` (e.g.
`if (useRealIdv) install(BackendIdvModule()) else install(TestIdvModule)`),
swap the test-module branch for the stub.

**b.** In `backend/backend-functional-test-module/src/testFixtures/kotlin/BUILD.bazel`, add the
project's testFixtures target to the `deps` of `backend_functional_test_module`:

```python
"//backend/backend-orders/backend-return-orders/src/testFixtures/kotlin:backend_return_orders",
```

**c.** Optional: remove the dependency on the real module's main target from the same `deps`,
but only if nothing else imports from it and the build still passes. The speed-up comes from not
installing the real module, not from the dependency:

```python
# REMOVE only if the build still passes
"//backend/backend-orders/backend-return-orders/src/main/kotlin:backend_return_orders",
```

### 5. Update integration tests in the same project (and obvious dependents)

Tests in the project you just stubbed almost always need the real wiring
back — and in practice, **most of them do, not just the IDV-named ones**.
Bulk-migrate the whole project's integration tests rather than waiting
for each one to surface from CI; it cuts iteration count drastically.

```bash
find {project} -path "*/integrationTest/*" -name "*Test.kt"
```

For each, check whether a `Test*Module` exists in the project's
testFixtures:

```bash
find {project} -name "Test*Module.kt" -path "*/testFixtures/*"
```

**Prefer `.addOverrideModules(TestFeatureNameModule)` over the production
module** — `Test*Module` typically layers fakes for external services and
spares the test from real network calls. Use the production module only
when no `Test*Module` exists or the test specifically asserts production
wiring.

```kotlin
@get:Rule
val rule: FaireTestRule = FaireBackendTestRule.Builder()
    .addOverrideModules(TestBackendReturnOrdersModule)  // ✅ test fakes
    .build()
```

Same-domain tests outside the project are the next place to look. Search
broadly with the feature name (avoid over-fitting the keyword list):

```bash
grep -rl "FaireBackendTestRule" --include="*Test.kt" backend/ \
  | xargs grep -l "{feature-keyword}"
```

#### Bulk-migrate via script

Hand-editing every test class is tedious and error-prone. The five rule
shapes you'll see are mechanical to rewrite. See
`references/test-migration-patterns.md` for the full Python script —
roughly:

1. No existing `.addOverrideModules()` — insert one before `.build()`
2. `.addOverrideModules(Foo)` on one line — append: `(Foo, TestX)`
3. `.addOverrideModules(Foo, Bar)` on one line — append: `(Foo, Bar, TestX)`
4. `.addOverrideModules(...)` with each arg on its own line — insert
   `TestX,` before the closing paren, matching the existing indent
5. Bare `FaireBackendTestRule()` (no Builder) — rewrite to the Builder
   chain with `.addOverrideModules(TestX).build()`

Watch for tests that _inherit_ the rule from a base class
(`SomeBaseTestBase`). Migrate the **base class** instead — the subclasses
come along for free. Tests using `MiskTest`, raw `FaireTestRule`, or
`@Disabled` need no migration.

#### Add `testFixtures` deps to consumer projects

When migrated tests live outside the stubbed project, each test target whose files now import
`TestFeatureNameModule` needs the stubbed project's testFixtures target in its `BUILD.bazel`
`deps`. The build fails with `Unresolved reference 'TestFeatureNameModule'` otherwise (see
[fix-bazel](../fix-bazel/SKILL.md)). Find the files in one pass, then add the dep to the `BUILD.bazel` next to each:

```bash
grep -rl "import com.faire.{feature}.TestFeatureNameModule" backend/ --include="*.kt" \
  | xargs -n1 dirname | sort -u
```

### 6. Iterate using triage

Run a small sample, classify each failure, and apply the matching fix:

1. Run **3 unrelated integration tests** from different domains (not the
   stubbed feature). They should pass.
2. Run a few same-domain tests you migrated in step 5.
3. For each failure, follow `references/failure-triage.md`:
   - `NotImplementException` → add a minimal default to the stub
   - missing endpoint / not bound → add `.addOverrideModules(...)` to the test
   - duplicate binding → drop the conflicting binding from the stub
4. Once local sampling is clean, push and let CI surface the long tail.

#### Getting the actual failing test names from CI

When CI fails, the `dev-backend-backend` Buildkite log is misleading:
`TEST_DISTRIBUTION_MAX_FAILED_TESTS=10` aborts the run after 10 failures,
and the log fills up with `*VerifyTestExecution FAILED` cascade noise
that doesn't name the actual failing test classes.

Pull the real list from Datadog CI Visibility instead:

```text
mcp__datadog__get_datadog_tests
  repo:         backend
  pull_number:  {pr-number}
  status:       fail
  limit:        100
```

Each row gives `test.suite`, `test.method`, and the `error.message`
(usually the exact `Interface.method not implemented` text or the
domain-decision assertion that failed). Group by error message and
decide per the heuristic:

| Error message shape                                                                                     | Action                                           |
| ------------------------------------------------------------------------------------------------------- | ------------------------------------------------ |
| `Foo.someUnitReturningMethod not implemented` (called from a setup-fixture path many tests share)       | No-op default in stub                            |
| `Foo.someReadReturningMethod not implemented` (caller branches but test doesn't assert on the value)    | Minimal default (null / empty / sentinel)        |
| `Foo.someDomainMethod not implemented` (test asserts on the effect)                                     | Migrate the test                                 |
| `Expected WAITING_ON_REVIEW but was NEW` / `expected: BRAND_CONTACTED but was: NEW`                     | Real IDV/risk rules set state — migrate the test |
| Infra noise (`Unable to acquire JDBC Connection`, `MySqlTestConnectionException`, `PsiSubstitutorImpl`) | Ignore — unrelated to the stub                   |

## Quality checklist

- [ ] `FakeBackend{Feature}Module` in the implementation project's testFixtures, with all
      `Fake*` classes `private` and in the same file
- [ ] Every direct interface binding from the real module is covered (or
      deliberately skipped with a comment, e.g. for sibling-owned bindings)
- [ ] `{project}/src/testFixtures/kotlin/BUILD.bazel`: `testonly` library that
      associates the project's main target and depends on `core_test_infrastructure`
- [ ] Neighbour component-test targets that depend on that testFixtures target pass
- [ ] `FaireServiceTestModule` swapped to install the stub
- [ ] `backend-functional-test-module/src/testFixtures/kotlin/BUILD.bazel`:
      testFixtures dep added in the same commit as the `FaireServiceTestModule` swap
- [ ] Same-project integration tests bulk-migrated with
      `.addOverrideModules(TestFeatureNameModule)` (or `withReal*()` helper)
- [ ] Test targets whose files import `TestFeatureNameModule` have the
      stubbed project's testFixtures target in their `BUILD.bazel` `deps`
- [ ] Lint: `bazel build //{project}/src/testFixtures/...` (this also builds Detekt lint
      targets under the tree, since they aren't tagged `manual`)
- [ ] Compile: `bazel build //backend/...`
- [ ] Local sample: a handful of same-project tests + 3 unrelated tests pass
- [ ] CI is green (or remaining failures pulled from
      `mcp__datadog__get_datadog_tests` and triaged via
      `references/failure-triage.md`)

## Quick commands

```bash
# Find the real module
find {project} -name "*Module.kt" -path "*/main/*"

# Find the existing test module, if any
find {project} -name "Test*Module.kt" -path "*/testFixtures/*"

# Find integration tests in the project to update
find {project} -path "*/integrationTest/*" -name "*Test.kt"

# Lint the new testFixtures
bazel build //{project}/src/testFixtures/...   # also builds Detekt lint targets under the tree

# Run a single test class
bazel test //{project}/path:{target} --test_filter='.*SomeTest.*'   # find {target} via bazel query //{project}/...
```

## Performance expectations

After a successful migration:

- **Test execution**: 20–40% faster (no DB / external-service calls in stubs)
- **Compilation**: little change, because the testFixtures target `associates` the main target

## References

- `references/failure-triage.md` — decision tree, failure types, validation strategy
- `references/stub-patterns.md` — when to use no-op / null / boolean / state defaults
- `references/common-mistakes.md` — anti-patterns and gotchas
- `references/test-migration-patterns.md` — bulk-migration script for the
  five `.addOverrideModules()` rule shapes you'll encounter

## Resources in the codebase

- `core/core-test-infrastructure/src/main/kotlin/com/faire/test/ThrowingProxy.kt`
- `backend/backend-functional-test-module/src/testFixtures/kotlin/com/faire/test/FaireServiceTestModule.kt`
- Existing example (predates `Fake*` naming):
  `backend/backend-testimonials/src/testFixtures/kotlin/com/faire/testimonials/StubTestimonialsModule.kt`
