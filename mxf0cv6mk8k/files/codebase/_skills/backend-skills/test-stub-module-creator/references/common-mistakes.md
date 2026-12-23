# Common mistakes

❌ **Over-implementing upfront.** Don't copy logic from the real
implementation. Start with `throwingProxy` and add minimal defaults only
when triage proves a test needs them.

❌ **Wrong location.** Put the stub in the implementation project's
testFixtures (`backend-return-orders/src/testFixtures/`), not the `-api`
subproject's.

❌ **`Stub*` names.** Use `FakeBackend{Feature}Module` and `Fake{Interface}`.

❌ **Stubbing an interface a sibling module already binds.** Some interfaces
are bound by neighbouring modules that the parent also installs (e.g.
`BusinessIdentifierService` is bound by `BusinessIdentifierModule`,
installed transitively via `BackendRiskModule`). The original module's
`bind<X>().to<RealX>()` was deduplicated by Guice as an identical binding;
your stub binding to a different target trips
`[Guice/BindingAlreadySet]`. Drop those bindings from the stub and let
the sibling own them.

❌ **Skipping the override on tests in the same project.** Same-project
integration tests almost always need the real wiring. Add
`.addOverrideModules(TestFeatureNameModule)` (or the project's existing
test helper, e.g. `.withRealIdv()`) when you migrate them.

❌ **Using the production module instead of `Test*Module`.** Always check
for `Test*Module.kt` in the project's testFixtures first — it usually
layers fakes for external services on top of the real module. Production
modules may try to talk to real external services in tests.

❌ **Forgetting to update `FaireServiceTestModule`.** Creating the stub is
not enough. The default install in `FaireServiceTestModule` has to be
swapped over for any test to benefit.

❌ **Adding too many dependencies.** Beyond the main and `-api` targets, the
stub should only need `core-test-infrastructure`. If you're tempted to add
more, you're probably over-implementing the stub.

❌ **Installing sub-modules.** Stub modules should not install job queues,
tasks, email compilers, or other heavy modules. Their whole point is to
avoid that cost.

❌ **`@Suppress` on the stub or its tests.** If you find yourself reaching
for `@Suppress`, the real fix is in the stub's defaults or the test rule.
