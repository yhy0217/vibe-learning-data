# Replacement recipes

Monolith component tests only. Pass `backend` as the search root and let
`rg --glob` recurse. Do **not** pass `backend/backend-*/**/src/componentTest`
as a shell path — without `globstar`, bash does not expand `**`, so the usual
`backend/backend-<name>/src/componentTest` layout is missed.

```bash
rg -n "<pattern>" --glob '**/src/componentTest/**/*.kt' backend
```

## Installing extra modules

`FaireTestRule.Builder.extraModules(...)` **replaces** the extra-module list
(`this.extraModules = ImmutableList.copyOf(...)`). A second `.extraModules(Foo)`
drops every extra already listed.

| Rule                                         | How to add a module                                                 |
| -------------------------------------------- | ------------------------------------------------------------------- |
| `BackendComponentTestRule`                   | `.addModules(Foo)` (appends; merged separately from `extraModules`) |
| `FaireTestRule` / `FairePersistenceTestRule` | `.addExtraModules(Foo)` (appends)                                   |
| Existing `.extraModules(A, B)` list          | Put `Foo` **in that same call**: `.extraModules(A, B, Foo)`         |

Never add a second `.extraModules(...)` call on a builder that already has one.

## 1. EventPublisher doubles

Search with:

```bash
rg -n "EventPublisher" --glob '**/src/componentTest/**/*.kt' backend
rg -n ": EventPublisher" --glob '**/src/componentTest/**/*.kt' backend
rg -n "class \w+EventPublisher" --glob '**/src/componentTest/**/*.kt' backend
```

`EventPublisher` ≠ `EventBus`. Shared types (`core/core-events/src/testFixtures`):

| Local double                                            | Replacement                               |
| ------------------------------------------------------- | ----------------------------------------- |
| No-op `EventPublisher` (empty publish methods)          | `NoopEventPublisherModule`                |
| Forwards to `TestEventBus` (`ForwardingEventPublisher`) | Pattern 3 (keep `bind<EventPublisher>()`) |
| Failing / recording publisher                           | Pattern 3                                 |

```kotlin
// BackendComponentTestRule — append
.addModules(NoopEventPublisherModule)

// FaireTestRule / FairePersistenceTestRule — append
.addExtraModules(NoopEventPublisherModule)

// Already has .extraModules(A, B) — extend that same call
.extraModules(A, B, NoopEventPublisherModule)
```

Do **not** install `TestEventsModule()` or inject `TestEventBus` in place of
an `EventPublisher` binding. `TestEventsModule()` / `BackendDbInfraTestModule`
bind `EventBus` only. Tests whose SUT injects `EventPublisher` (for example
`BrandRedactorTest`) still need `bind<EventPublisher>()`.

Do not install `com.faire.events.TestEventsModule`.

**Bazel:** `//core/core-events/src/testFixtures/kotlin:core_events`

## 2. Empty action-scoped providers

Search with:

```bash
rg -n "EmptyOptional(BrandToken|MutableUserSessionData|RetailerToken)Provider" \
  --glob '**/src/componentTest/**/*.kt' backend
rg -n "ActionScopedProvider<Optional<" --glob '**/src/componentTest/**/*.kt' backend
```

**Shared types** —
`backend/backend-common/src/testFixtures/kotlin/com/faire/core/session/ActionScopedTestProviders.kt`

- `EmptyOptionalBrandTokenProvider`
- `EmptyOptionalMutableUserSessionDataProvider`
- `EmptyOptionalRetailerTokenProvider`
- `FixedOptionalBrandTokenProvider` / `ActionScoper.withBrandToken` when the
  test needs a non-empty brand token

Delete the local class and import `com.faire.core.session.<Name>`.

For an inline `bindProvider` of `Optional<Token<BRAND>>` to
`EmptyOptionalBrandTokenProvider`, delete that `bindProvider` call. If nothing is
left in the `ActionScopedProviderModule`, delete the module too. Then add the
shared `com.faire.core.session.EmptyOptionalBrandTokenModule`:

```kotlin
// BackendComponentTestRule — append
.addModules(EmptyOptionalBrandTokenModule)

// Inside a KAbstractModule
install(EmptyOptionalBrandTokenModule)
```

**Bazel:** `//backend/backend-common/src/testFixtures/kotlin:backend_common`

## 3. Fakes → owner `testFixtures`

Apply SKILL.md pattern 3 to each class or anonymous object in a
`src/componentTest` file that implements a production interface. Add the
owner's testFixtures label to each consumer test target's `deps`.

## 4. Hand-rolled Transactor

Search with:

```bash
rg -n "object : Transactor" --glob '**/src/componentTest/**/*.kt' backend
rg -n "class \w+Transactor" --glob '**/src/componentTest/**/*.kt' backend
```

| Situation                                               | Replacement                                                                                                                                                       |
| ------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `BackendComponentTestRule` / `FairePersistenceTestRule` | Delete the local object only. Keep or add `@Inject lateinit var transactor: Transactor`. Do not remove an existing inject field. Do not install `FakeTransactor`. |
| No-DB `FaireTestRule`, no session use                   | `FakeTransactor`                                                                                                                                                  |
| No-DB `FaireTestRule`, simple session ops               | `SimpleTestTransactor(session)`                                                                                                                                   |
| Separate write vs read sessions                         | skip                                                                                                                                                              |
| `Transactor by FakeTransactor { }` with extra overrides | skip (already based on the shared type)                                                                                                                           |

Both types: `com.faire.persistence` in
`core/core-persistence/src/main` (not `testFixtures`).

**Bazel:** `//core/core-persistence/src/main/kotlin:core_persistence` (usually
already present)

## 5. Action-scoped module combo

Search with: files that install **all four** of
`NoopLocalizationModule(onlyBindLocaleKey = true)`,
`ActionScopedRequestInformationModule`,
`ActionScopedHttpServletRequestModule`, and no-arg
`TestActionScopedCurrencyLocaleKeyModule()`. Include files that also install
unrelated extras (`TestStringTranslatorModule`, settings, fakes). Skip only a
partial combo, default `NoopLocalizationModule()` (`onlyBindLocaleKey = false`),
or a non-default locale-key module.

Replace those four installs with `ActionScopedComponentTestModule`, keeping
other extras. Append using the table in **Installing extra modules**:

```kotlin
import com.faire.test.ActionScopedComponentTestModule

// BackendComponentTestRule
.addModules(ActionScopedComponentTestModule)

// FaireTestRule / FairePersistenceTestRule
.addExtraModules(ActionScopedComponentTestModule)

// Existing .extraModules(A, B, NoopLocalizationModule(onlyBindLocaleKey = true), ...)
// — drop the four combo modules from that same call and add ActionScopedComponentTestModule
.extraModules(
    ActionScopedComponentTestModule,
    A,
    B,
)
```

`ActionScopedComponentTestModule` already installs:

- `NoopLocalizationModule(onlyBindLocaleKey = true)`
- `TestActionScopedCurrencyLocaleKeyModule()` (`CurrencyLocaleKey.USA_ENGLISH`)
- `ActionScopedRequestInformationModule`
- `ActionScopedHttpServletRequestModule`

Skip when:

- Localization is `NoopLocalizationModule()` / `onlyBindLocaleKey = false`
  (binds `InternationalSetting`, `BrandPreviewLocales`, `LocaleKeyUtils`)
- The locale-key install is `ActionScopedLocaleKeyModule(...)`,
  `TestActionScopedCurrencyLocaleKeyModule` with a non-default
  `currencyLocaleKey`, or any other locale-key module
- Only a partial combo is present

Bazel label: `//backend/backend-component-test-infrastructure/src/testFixtures/kotlin:backend_component_test_infrastructure`

## Adding Bazel deps

Do not edit `build.gradle.kts`. Add to the component-test (or testFixtures)
target `deps` list, alphabetically.

On a strict-deps miss, the Kotlin compile output prints a `buildozer 'add deps
...'` command — apply it verbatim. Load [fix-bazel](../../fix-bazel/SKILL.md) if the build still fails.

## Validate

Load `run-bazel`. From repo root:

```bash
bazel build //backend/<module>/src/componentTest/... //backend/<module>/src/testFixtures/...
```

Omit a package that does not exist. For a pattern 3 move, also build
`//<owner-module>/src/testFixtures/...`. Detekt targets under those trees build
as part of `bazel build`. If a double's observable behavior changed, also:

```bash
bazel test //backend/<module>/src/componentTest/<package>:<target>
```
