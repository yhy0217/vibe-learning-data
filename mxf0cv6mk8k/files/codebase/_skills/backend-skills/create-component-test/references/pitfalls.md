# Common pitfalls and anti-patterns (rule-agnostic)

These apply to every component test regardless of rule. For `BackendComponentTestRule`-specific
pitfalls (seeders, `TestEventBus`, builder ordering, H2/MySQL), see `backend-component-test-rule.md`.

- **Injector caching (the default) + class-field `mockk()` is a stale-mock trap.** When caching is enabled (unless the test uses `@DisableInjectorCache`), the injector and its
  instances (the SUT and any `.toInstance(mockk(...))` binds) are reused across methods, but
  per-test-instance class fields like `private val fakeFoo: FakeFoo = mockk(relaxed = true)` are
  recreated for each method. The SUT keeps its reference to the **first** method's mock, so a later
  `every { fakeFoo... }` stubs the new instance and **never fires** — the test passes for the wrong
  reason. Resolve it by making the fake a `@Singleton @Inject` class implementing `ResettableFake`
  (published in testFixtures when reusable), injected into both the SUT path and the test, and let
  the class use the default cached injector. Do **not** resolve it by adding `@DisableInjectorCache`:
  on a DB-backed rule every test method then rebuilds the injector + H2 schema (~4–5s flat per
  method — a 20-method class pays ~90s of pure setup and will get flagged as a CI-runtime regression).
  A uniform ~4–5s floor on every method in the test report is the signature of a missing injector
  cache.

- **The auto-resolver silently mocks what it cannot resolve.** `withClassUnderTest` resolves
  implementations from the `META-INF/service-deps.txt` resources on the test's runtime classpath. A
  collaborator whose implementation is not on that classpath comes up as a strict mock and fails at
  runtime with `no answer found for ...`, not at injector creation (`SKILL.md` §3). When the SUT cone
  crosses into a module the Bazel target doesn't depend on, add that module to the deps or bind the
  class explicitly in the test module. Never declare a component test done after an IDE compile
  alone — run the Bazel target.

- **`WireAdapter` recipe.** Don't `mockk<WireAdapter>()` — generic erasure makes the stubs/verifies
  awkward. Install `NoopStringTranslatorModule` and `bind<WireAdapter>().to<UncachedWireAdapter>()`;
  the no-op translator is enough for proto-conversion tests that don't assert on translated strings.

- **Don't mock every constructor dependency.** A component test with no real collaborators is a unit
  test with extra ceremony — make it a real unit test on the extracted logic, or use real
  collaborators.

- **Don't over-comment the test.** This is a frequent review nit. No class-level KDoc narrating the
  conversion or wiring; no comments that restate what the code plainly does
  (`// seed a brand`, `// call the service`, `// assert the result`). Test names already describe
  intent. Comment only a genuinely surprising line — e.g. a non-obvious mock or a `withMySql()`
  reason — and keep it to one line. When in doubt, delete the comment.

- **Don't define a private named module/object for a handful of binds.** When the test needs a few
  inline binds that don't already belong to a published test module, drop them into an **anonymous**
  `KAbstractModule` passed directly to `addModules(...)`. A `private object MyFakesModule :
InstallOnceModule()` next to the test hides the binds from the rule's module list, invites
  copy-paste, and grows into a shadow `*BindingsModule`. If the same binds repeat across tests,
  promote them to a published `TestXxxModule` in `testFixtures`.

  ```kotlin
  // Good — anonymous module inline with the rule's other modules.
  BackendComponentTestRule.Builder()
      .addModules(
          BackendDbInfraTestModule,
          object : KAbstractModule() {
              override fun configure() {
                  bind<FacebookService>().to<FakeFacebookService>()
                  bind<TwitterAdsService>().to<FakeTwitterAdsService>()
              }
          },
      )
      .withClassUnderTest(SomeHandler::class)
      .build()

  // Bad — a named private module just to hide the same binds.
  private object VendorFakesModule : InstallOnceModule() { /* ... */ }
  ```

- **Don't replace `withClassUnderTest(...)` auto-resolution with a hand-rolled mirror.** When the
  auto-resolver binds something successfully, a parallel `bind<X>().to<Y>()` "for explicitness" is
  redundant. Use `Modules.override(...)` only when the test needs different behavior than the default.

- **Don't install the SUT's heavy production module just to satisfy a few binds.**
  `BackendRiskModule`, `BackendRetailersModule`, etc. each pull in 100+ collaborators. Let
  `withClassUnderTest(...)` auto-resolve the closure, install a small extracted sub-module
  (`cross-module-internal-wiring.md` Option A), or bind the few seams inline.

- **Write the test in the module that owns the SUT**, not the module the original test happened to
  live in. SUT `RealBusinessIdentifierService` in `backend-brands` → the test goes in `backend-brands`.

- **Don't `@Suppress` to silence Detekt.** Workspace rule. Fix the underlying issue.

- **Bazel test execution flags.** Don't add `--config=faire_remote_executor` on macOS (Linux-only).
  For local serialization when tests share a database/service instance, use `--local_test_jobs=1` alone — never
  add a low `--jobs` (it throttles every Bazel action, including remote-cache fetches, not just test scheduling;
  see `.bazelrc`). Don't add `--local_test_jobs=1` on a cloud agent either (remote executors isolate per test).

- **`ActionScoped` deps not available outside an action context.** If the SUT's code path
  dereferences an `@CurrentUser ActionScoped<T>` (or similar) and no action scope is active, Guice
  throws at runtime. Two options: (a) seed inputs so the action-scoped branch is never reached — the
  simplest fix; (b) install an inline `ActionScopedProviderModule` to bind a constant for the test
  (full recipe in `SKILL.md` §5).
