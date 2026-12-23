---
name: component-test-fixture-cleanup
description: >
  Find shared or redundant component-test setup in the Faire backend monolith and
  replace it with shared test fixtures so tests reuse one copy. Use when duplicated
  EventPublisher / Transactor / ActionScopedProvider fakes, empty action-scoped
  providers, module-local fakes that belong in testFixtures, or repeated
  NoopLocalizationModule + ActionScoped* combos appear across component tests.
  Trigger phrases: "component test fixture cleanup", "reuse component test fixtures",
  "NoopEventPublisherModule", "ActionScopedComponentTestModule",
  "EmptyOptionalBrandTokenProvider", "FakeTransactor", "hand-rolled EventPublisher",
  "component test fixtures". Do not use for converting integration tests to component
  tests (that is create-component-test) or for CRM fake derivation cleanup (that is
  crm-test-cleanup). Scans backend/backend-* component tests only.
disable-model-invocation: true
metadata:
  id: 3610632a-f0af-4e8a-afe0-2cef0cc63a9b
  version: 10
  product_area: BACKEND_TEST_INFRA
---

# Component test fixture cleanup

Find shared or redundant setup across **backend monolith** component tests
(`backend/backend-*` only) and replace it with shared fixtures so tests reuse
one copy. Do not touch tests in other top-level services (`payments/`, `crm/`,
`catalogs/`, `shipping/`, `core/`, …), but pattern 3 can add a fake to their
`testFixtures`.

This skill **edits tests, owner-module `testFixtures`, and `BUILD.bazel`**. It
does not commit, push, or open a PR. The orchestrator in
[`.agents/component-test-fixture-cleanup/automation-prompt.md`](../../component-test-fixture-cleanup/automation-prompt.md)
owns git, the draft PR, CI, Faire Review, and review requests.

Replacement snippets, grep patterns, and Bazel labels:
[`references/replacement-recipes.md`](references/replacement-recipes.md).

## When this activates

- Shared or redundant component-test setup that should live in one fixture
- A component test defines its own `EventPublisher`, empty action-scoped
  provider, `Transactor`, or the four-module action-scoped combo
- A test file defines a fake of a production interface
- The same other file-local helper appears in 2+ tests in one module

## Scope

Scan monolith `backend/` component tests only (`rg --glob
'**/src/componentTest/**/*.kt' backend` — see recipes). Do not pass a bash
`**` path.

Skip a match when:

- The double is a custom `Transactor` that pattern 4 leaves
- The locale-key module is not default `TestActionScopedCurrencyLocaleKeyModule()`
- Localization is `NoopLocalizationModule()` / `onlyBindLocaleKey = false`
  (not `onlyBindLocaleKey = true`)
- A helper that is not a production-interface fake exists in one test file only
- The change would require production-code edits

Hand-rolled `Transactor` objects on `BackendComponentTestRule` /
`FairePersistenceTestRule` are **not** skips — apply Pattern 4 (delete the
local double, keep `@Inject Transactor`).

Cap a single run to a **reviewable batch**: at most 3 modules or about 10 files.
Pattern 3 owner modules count toward the cap.
Prefer one pattern (or one module cluster) per run. Leave the rest for a later
run.

## Patterns (apply in order)

### 1. Hand-rolled `EventPublisher` doubles

`EventPublisher` and `EventBus` are different Guice types. Do not swap one for
the other.

- `com.faire.core.event.TestEventsModule()` binds `EventBus` → `TestEventBus`.
  It does **not** bind `EventPublisher`.
- `BackendDbInfraTestModule` installs `TestEventsModule()`, so it also does
  **not** bind `EventPublisher`.
- `NoopEventPublisherModule` binds `EventPublisher` → `NoopEventPublisher`.

Replace a file-local / inner `EventPublisher` **only** when it is a no-op
(empty `publish` / `publishAsync` / `publishBatch`). Install
`NoopEventPublisherModule` and delete the local class. Append the module
(see **Installing extra modules** in the recipes file). Do not call
`.extraModules(...)` a second time.

Do **not**:

- Install `TestEventsModule()` or inject `TestEventBus` as a substitute for an
  `EventPublisher` binding
- Drop `bind<EventPublisher>()` because `BackendDbInfraTestModule` /
  `TestEventsModule()` is already installed
- Drop the binding for adapters such as `ForwardingEventPublisher` that
  implement `EventPublisher` by forwarding to `TestEventBus` (see
  `BrandRedactorTest`). The SUT still consumes `EventPublisher`
- Swap a failing or recording publisher for `NoopEventPublisherModule`

Forwarding, recording, and failing publishers go to pattern 3.

Do **not** use `com.faire.events.TestEventsModule`.

Add Bazel dep `//core/core-events/src/testFixtures/kotlin:core_events` when
adding `NoopEventPublisherModule`. On a strict-deps miss, apply the
`buildozer 'add deps ...'` command from the compile output.

### 2. Duplicated empty `ActionScopedProvider` implementations

Replace inline `EmptyOptionalBrandTokenProvider`,
`EmptyOptionalMutableUserSessionDataProvider`,
`EmptyOptionalRetailerTokenProvider`, and the same empty-optional shape with
the shared types in
`backend/backend-common/src/testFixtures/kotlin/com/faire/core/session/ActionScopedTestProviders.kt`.

Replace an inline `bindProvider` of `Optional<Token<BRAND>>` to
`EmptyOptionalBrandTokenProvider` with `EmptyOptionalBrandTokenModule`.

Add Bazel dep `//backend/backend-common/src/testFixtures/kotlin:backend_common`
when missing.

### 3. Fakes that belong in `testFixtures`

**Production-interface fakes** move out of the test file on first use, to
`src/testFixtures` of the module that owns the interface (for `X-api`, the
implementation module `X`; it can be outside `backend/`). If the owner already
has a fixture with the same behavior, or one you can extend without changing
its callers, bind it and delete the local class. Otherwise use this shape and
bind it with `bind<X>().to<FakeX>()`:

```kotlin
@Singleton
class FakeX @Inject constructor() : X, ResettableFake
```

Implement `ResettableFake` only when the fake holds state. Use one fixture per
behavior, named by behavior (`FakeFailingEventPublisher`).

Keep these in the test file:

- Doubles that patterns 1, 2, 4, or 5 replace
- Custom `Transactor` doubles that pattern 4 leaves
- `Fake*Test` classes, `Fake*` DTOs, framework adapter stubs, SUT subclasses

**Other local helpers** move to the module's own `src/testFixtures` only when
the same helper appears in **2+ test files**.

Use `internal` only when all consumers are in the same module. A new
directory needs a `BUILD.bazel` (copy a sibling). After the move, do "Check
auto-bind after you add a fake" in [create-component-test](../create-component-test/SKILL.md) §5.

### 4. Hand-rolled `Transactor` objects

On `BackendComponentTestRule` or `FairePersistenceTestRule`, **apply** this
cleanup: delete the local `Transactor` object (and any
`bind<Transactor>().toInstance(...)` of it). Those rules already bind a real
`Transactor`. If the test calls `transactor.callPrimary` (or similar), it
**must** keep `@Inject lateinit var transactor: Transactor`. Add that field
when the local object was the only handle. Do **not** delete an existing
`@Inject Transactor` field.

Do **not** install `FakeTransactor` / `SimpleTestTransactor` on those rules.

Replace with `FakeTransactor` (no session needed) or `SimpleTestTransactor`
(needs a session) from `core/core-persistence/src/main`
(`com.faire.persistence`) **only** on no-DB `FaireTestRule` setups, or tests
that never open a session.

**Leave it** when the hand-rolled version is custom: separate write vs read
sessions, `object : Transactor by FakeTransactor { ... }` with extra
overrides, or behavior `FakeTransactor` / `SimpleTestTransactor` do not
provide.

These types live in `src/main`, not `testFixtures`. Add
`//core/core-persistence/src/main/kotlin:core_persistence` only if the target
does not already depend on it.

### 5. Repeated inline action-scoped module combos

Replace tests that install **all four of these** (other extraModules may
remain):

- `NoopLocalizationModule(onlyBindLocaleKey = true)` — not the default
  `NoopLocalizationModule()` (`onlyBindLocaleKey` defaults to `false`)
- `ActionScopedRequestInformationModule`
- `ActionScopedHttpServletRequestModule`
- `TestActionScopedCurrencyLocaleKeyModule()` with **no arguments** (default
  `CurrencyLocaleKey.USA_ENGLISH`)

with `ActionScopedComponentTestModule` from
`backend/backend-component-test-infrastructure/src/testFixtures`.

That object always installs `NoopLocalizationModule(onlyBindLocaleKey = true)`
plus `TestActionScopedCurrencyLocaleKeyModule()` (USA English currency locale).
Default `NoopLocalizationModule()` also binds `InternationalSetting`,
`BrandPreviewLocales`, and `LocaleKeyUtils` via `BaseLocalizationModule`; the
`onlyBindLocaleKey = true` path skips those. Swapping the default constructor
would drop those injectables.

It is **not** a substitute for:

- `NoopLocalizationModule()` / `NoopLocalizationModule(onlyBindLocaleKey = false)`
- `ActionScopedLocaleKeyModule(...)` (binds `LocaleKey`, including
  `RETAILER_LOCALE` / `LocaleKey.ENGLISH`)
- `TestActionScopedCurrencyLocaleKeyModule` constructed with a non-default
  `currencyLocaleKey`
- any other locale-key module

Skip those tests. Keep extra modules (`TestStringTranslatorModule`, settings,
fakes) by appending `ActionScopedComponentTestModule` into the existing
install list (see **Installing extra modules** in the recipes file). Do **not**
replace a partial combo (only localization, or only the two ActionScoped
request modules).

Add Bazel dep
`//backend/backend-component-test-infrastructure/src/testFixtures/kotlin:backend_component_test_infrastructure`
when missing.

## Per-finding workflow

1. Apply the replacement. Do not add comments. Append extra modules; never
   call `.extraModules(...)` a second time (see recipes **Installing extra
   modules**).
2. Add missing `BUILD.bazel` deps. Keep `deps` alphabetically sorted. **Do not**
   edit `build.gradle.kts`.
3. Load `run-bazel` and [fix-bazel](../fix-bazel/SKILL.md). Validate the affected module:

   ```bash
   bazel build //backend/<module>/src/componentTest/... //backend/<module>/src/testFixtures/...
   ```

   Skip a missing `testFixtures` package. For a pattern 3 move, also build
   `//<owner-module>/src/testFixtures/...`. If the double's behavior changed,
   run the affected component-test target too.

4. Load [fix-detekt](../fix-detekt/SKILL.md) if Detekt targets fail.
5. Stop and record the finding. The orchestrator commits one finding per
   commit. Ad-hoc runs may leave changes unstaged unless the user asked to
   commit.

## Safety

- Mechanical fixture swaps only. No production behavior changes.
- No `@Suppress`, `@Ignore`, or commented-out tests.
- Do not statically import `object` functions.
- Do not invent new shared fixtures. If a pattern recurs and no shared type
  exists, skip it and list it in the run summary. A pattern 3 move is not a
  new fixture.

## Output

Print a finding list:

```text
=== Component test fixture cleanup ===
APPLIED:
  1. <pattern> — <files> — <module>
SKIPPED:
  1. <path> — <reason>
UNTOUCHED_CANDIDATES:
  1. <path> — left for a later run
```

If a PR is opened, the body is only **why** (one sentence) and **what**
(bullets from APPLIED). No extra sections.

```markdown
Replaced duplicated component-test setup with shared fixtures so tests reuse one copy.

- <one line per APPLIED finding>
```
