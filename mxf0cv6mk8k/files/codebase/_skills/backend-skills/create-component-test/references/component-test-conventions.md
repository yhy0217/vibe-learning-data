# Component test conventions

Shared rules for backend component tests. Both `create-component-test` (writing them) and
`component-test-conversion-review` (reviewing conversions) read this file, so a rule stated here
should not be restated in either skill.

These are written as rules for **writing** a component test, and they are stated unconditionally.
A reviewer applies them only to what the change under review introduced or altered — a rule broken
by code the change did not touch is not that change's finding.

## Resolving the subject under test

A converted backend integration test lands on `BackendComponentTestRule` in almost every case, since
that is the rule covering database-backed entities owned by the monolith. Other rules exist for other
shapes — `FairePersistenceTestRule` for entities owned by a `*-persistence` module, plain
`FaireTestRule` when there is no database — but reach for one of those only when the subject clearly
does not fit the monolith case.

Let the rule resolve the subject: `BackendComponentTestRule.Builder().withClassUnderTest(...)` walks
the class's `@Inject` constructor and binds its closure for you. That method is defined on
`BackendComponentTestRule.Builder` alone — the base `FaireTestRule.Builder` does not have it, so a
test on the plain rule has to bind its subject some other way.

Constructing the subject by hand — `builder = RealThing(dep, dep, dep)` in `setup()` — defeats this.
Nothing then proves the production binding works, and the missing dependencies get filled with
mocks, which is usually how a test ends up over-mocked. Resolve it from the injector instead.

The same goes for a provided binding: inject it (`@Inject @field:ForSunco lateinit var gson: Gson`)
instead of calling the module's `@Provides` function from the test. If the module that provides it
is too heavy for a light rule, move the provider into a small production module that the heavy one
installs, and install only that (`cross-module-internal-wiring.md`, Option A; `SuncoGsonModule` is
the precedent). Another test that calls a provider directly is not a reason to copy it.

Skipping `withClassUnderTest` is reasonable when the subject depends on an interface with several
implementations, when the test deliberately exercises a non-default one, or when the closure is
small enough that explicit binds read better. Those are deliberate choices, not hand-assembly.

## Binding collaborators

Work down this list and stop at the first option that fits:

1. the real implementation — real DB, real validators, real `*Queries`, real lightweight services;
2. an existing shared fixture — grep for `Fake*`, `Noop*`, `Stub*` or `Test*` implementations of the
   interface and for modules that bind it (`Stub*Module`, `Fake*Module`, `Test*Module`), most of
   which live in a `testFixtures/` source set;
3. a new `Fake<ServiceName>` in the `testFixtures` source set of the module owning the production
   interface, so every test binds the same one (for an interface in an `X-api` module, the
   implementation module `X`);
4. `mockk`, last.

Fake only what is genuinely awkward to run: external vendor clients, out-of-process infrastructure
(S3, Dynamo, Kinesis), time and randomness, side-effecting messaging when the contract under test is
the payload, a specific failure path, or a collaborator that drags in several further dependencies
the test never exercises.

Put the double at the process boundary, not on the in-repo class in front of it. When the contract
under test is the request the code sends to another service, keep the wrapper that builds the
request real and fake the client: a recording fake such as `TestCrmServiceClient`, or a stub of the
client alone when the fake's module drags in too much. A mocked wrapper stays green when the
request it builds drifts.

Prefer a real implementation or a shared no-op even for a dependency the test never touches. Writing
`every { … }` stubs to script return values the assertions depend on is the clearest case to avoid —
that is the SUT depending on behaviour you have replaced.

Two habits to avoid. Do not hand-roll a private class implementing a production interface to satisfy
a dependency; that puts test-only behaviour on a production seam and every later test on the surface
copies it, even on first use (use item 3 above). And do not settle for a double because the real
implementation looks expensive — work out what binding it would actually take first. Sometimes it is one seeder call.

Before asking for a real implementation, read it and check what it derives its result from. Seeding
a persisted total will not exercise a calculator that recomputes from line items, so restoring the
real binding without the underlying rows just breaks the test. If no fixture can produce those
inputs, say so and fake the narrowest seam beneath it instead.

Keep test-only bindings in an anonymous `KAbstractModule` passed to `addModules(...)` rather than a
named private module beside the test.

## Seeding state

Drive setup through shared fixtures, in this order:

1. reuse an existing `*DbSeeder`, or `ServiceEventFixture` with the real consumer when another
   service owns the write path (glob `**/*DbSeeder.kt`; verify one exists before naming it);
2. add a default-valued parameter to the canonical seeder when it hard-codes a field you need to
   vary — the default keeps every existing caller working;
3. write a new `*DbSeeder` for a backend entity that has none.

Writing persisted state from a private helper on the test class is not a step in this list. It is a
last resort, justified only when the old test deliberately built something through a transaction
that no seeder can express — and worth saying so out loud when it happens. Otherwise the logic
belongs in the seeder, where every other test on the surface can reach it.

The common version of this mistake: seeding through the canonical seeder and then re-reading the row
to write a persisted domain field. That write is a default-valued seeder parameter that is missing,
and any boolean flag choosing whether it happens is another one. Read the seeder before concluding a
field has no home there.

Seeders set creation-time state. When the behaviour under test is a state _transition_, drive it
through the representative production flow rather than fabricating the end state.

## Carrying assertions over

Every assertion that moves to the new test must still be able to fail. Before carrying one over,
break the production line it pins, or flip the input that decides it, and watch the test fail; then
revert. If it still passes, fix it in this change and say so in the PR description. Matching the old
test is not coverage when the old line could not fail, and reviewers flag it either way. When one
line could not fail, check the class's other cases for the same cause.

When a case is deleted because it could never fail, name the production predicate it was meant to
pin and the test that covers that predicate now. If none does, add a case that can fail.

## Naming and structure

Name the class `<SutName>Test`, or `<SutName><Scenario>Test` when it covers one scenario or state of
a SUT that has other behaviour (`BrandOrderShipmentListenerShippedWaitingOnCarrierDataTest`). The
`componentTest/` source set already says what kind of test it is, so do not append `ComponentTest`.
Keep the original name when converting — renaming is churn and breaks git rename detection; if the
SUT or package changes, keep the scenario part of the old name. Mirror the SUT's package. Name test
methods after behaviour, not procedure.

If a component test with the same SUT and rule already exists, add the converted cases to it
instead of creating a second class, and rename it if its name becomes too narrow
(`StandardBrandOrderRuleRunnerTestOrderExclusionTest` became `StandardBrandOrderRuleRunnerTest`).
Create a new class only when the merged one would pass about 1,000 lines, or the package keeps one
class per feature.

Keep the body readable: no class-level KDoc, scenario setup visible in the test rather than hidden
behind boolean flags or seeder defaults, and helpers below the tests they serve. If what separates a
case from its neighbour is a value the seeder defaults, pass it explicitly, adding the default-valued
seeder parameter if it is missing; two cases whose bodies read the same get flagged as duplicates.
Inline a single-use helper when the test reads better without it.
