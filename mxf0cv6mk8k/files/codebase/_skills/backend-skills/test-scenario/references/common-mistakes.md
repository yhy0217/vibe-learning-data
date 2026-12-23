# Common mistakes

**Using `@DisableInjectorCache` when not needed** — Injector caching is now the default.
Disabling it recreates the injector per test method, which reduces the benefits of using
a TestScenario. Only use `@DisableInjectorCache` when the test has incompatible stateful fakes.

**Putting in-memory fake config in the Factory** — `FakeConversionRateRetriever`,
`FakeSecretConfigVars`, `FakeFaireDynamoDBClient`, etc. are in-memory objects. The
TestScenarioRunner records SQL statements and StatefulFake state — it has no way to
capture or replay configuration on plain in-memory fakes. These calls silently disappear
on replay, causing test failures that are hard to debug.

**Modifying DB tables before `testScenarioRunner.setup()`** — The runner checks for
unexpected table modifications and throws. Move all direct DB writes into the Factory
or after `setup()`.

**`logout()` only in the Factory for login tests** — On replay,
`RetailerUserTesterScenarioDataResetter` logs the user in again; later methods start
authenticated. Call `logout()` in `@Before` after `setup()`. Put MFA/security settings
there too when `DefaultSettingsMutator` must see them every method.

**`ResettableFake` setup only in the Factory** — Not replayed; cleared before each test.
Configure `FakeRetailersServiceClient`, settings overlays, etc. in `@Before` after `setup()`.

**Not extracting all needed fields** — If a test method uses `usaBrand` but you forgot
to include it on the scenario, you'll get a compile error. Audit all test methods for
what entities they reference before designing scenario fields.

**Duplicate factory for the same DB graph** — Before adding `{TestClass}TestScenario`, find an
existing `*TestScenario.Factory` whose `create()` already builds the same entities. Prefer
`testScenarioRunner.setup(existingFactory)` or `composeWith(existingFactory)` over re-running
the same signup/build sequence under a new cache key.

**Wrong naming or placement** — Nested `private class TestScenario` inside the test class,
generic `Scenario` / `TestScenario` type names, or scenario blocks in the middle of the test
class (e.g. right after `@Before`) make reviews and reuse harder. For new work, use file-bottom
`{TestClass}TestScenario` for single-use and a separate feature-named file for shared scenarios.

**Sharing mutable state across replayed tests** — `TestScenarioRunner.setup()` returns the
same cached scenario instance to every replayed test method. Only fields with a registered
`TestScenarioDataResetter` (such as `UserTester`) are reset between tests. Anything else —
including state held by collaborators that the scenario doesn't own — leaks from one
replay to the next.

The real hazards, in roughly the order they cause flakes:

1. **Stateful test infrastructure that isn't a `StatefulFake`** — `TestJobPublisher`'s
   queue, accumulated `EventBus` events, in-memory caches inside fakes, etc. These need
   explicit reset hooks. `FaireDirectEvergreenMarketplaceDiscountTest`'s flake was
   ultimately fixed (FD-340164) by resetting `TestJobPublisher` on replay, not by the
   fixture-level deep-copy that PR #250448 added.
2. **Mutable domain objects exposed on the scenario** — anything with `var` fields or
   internal mutable state. If you have one of these, give it a `TestScenarioDataResetter`
   or rebuild it per-test in `@Before`.
3. **Mutable containers actually mutated through a cast** — rare, but possible if some
   helper down-casts a `Map<K, V>` to `MutableMap<K, V>` or a `List<T>` to `MutableList<T>`.
   If you have evidence this is happening, rebuild the container per-test (or fix the
   bad cast).

What is **not** a hazard, and does not need defensive copying:

- **Wire-generated protos** (`Brand`, `Product`, `Image`, etc.) — every field is `val`,
  repeated fields go through `immutableCopyOf`, and the API exposes no mutators.
  `ADAPTER.encode`/`decode` round-trips on Wire proto scenario fields are not load-bearing
  and should not be added by default — they imply a hazard that doesn't exist, allocate
  on every access, and mislead future readers.
- **Read-only `Map<K, V>` and `List<T>`** built with `mapOf(...)`, `.associate { ... }`,
  `listOf(...)`, etc. Through their declared types, callers cannot `put`/`add`/`remove`.
  A test cannot mutate a scenario's `Map<Token<BRAND>, Product>` unless it explicitly
  down-casts it.

The rule:

> Do not expose **mutable state** from a TestScenario as a shared reference: mutable
> domain objects, mutable collaborators, or stateful test infrastructure that doesn't
> reset on replay. Wire protos and read-only collections of them are safe to share.

## Fixing it

Match the fix to the actual hazard:

- **Stateful collaborator leaks across replays** — give the collaborator a
  `TestScenarioDataResetter`, or reset it explicitly in `@Before` after
  `testScenarioRunner.setup()`. Do **not** try to "fix" this by deep-copying the
  scenario's fixture objects; the leak is in the collaborator, not the fixtures.
- **Mutable domain objects on the scenario** — store the immutable inputs that produced
  the object on the scenario and rebuild it per-test in a computed property or in
  `@Before`. Better: change the production type so it isn't mutable.
- **A `Map`/`List` that is genuinely being mutated through a cast** — fix the cast.
  `mapOf(...)`, `.associate { ... }`, `listOf(...)`, etc. all return read-only types that
  callers can't mutate without explicitly down-casting to `MutableMap`/`MutableList`.
  If something downstream is doing that, the right fix is at the cast site, not at the
  scenario. Per-test rebuild in a computed property is a fallback only when the cast is
  not under your control.

Notes:

- Use a plain `class` (not `data class`) for the scenario type (see Step 2 → Scenario type shape in SKILL.md).
