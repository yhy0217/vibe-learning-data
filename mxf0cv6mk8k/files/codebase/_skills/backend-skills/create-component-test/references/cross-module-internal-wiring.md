# Wiring across module boundaries (`internal` types)

Component tests often live in a different module from the SUT or its collaborators.
Kotlin's `internal` visibility blocks cross-module compile-time references, which is the
single most common reason a component test "feels stuck on Guice plumbing." Resolve it at
the source rather than papering over it in test infrastructure.

## Anti-pattern: a `Slim*BindingsModule` in `testFixtures`

If your test wants to bind `<Foo>().to<RealFoo>()` but `RealFoo` is `internal`, the
**wrong** move is to add a test-only `SlimFooBindingsModule` in the owning module's
`testFixtures` that exposes the binding. Test-only modules pulling in `internal`
production types are a sign that production wiring is over-bundled, not that the test
needs more glue. PR reviewers will push back.

## Decision: extract a production sub-module, relax visibility, or add a runtime dep

Pick the option that produces the smallest cross-module surface for the SUT path.

**Option A — Extract a small production sub-module.** Use this when a coherent group of
bindings is installed by a heavy parent module (e.g. `BackendRiskModule`,
`BackendRetailersModule`) and tests only need that group. Carve out a new
`<Group>Module : InstallOnceModule` in the owning module's `main`, move the binds
verbatim, and call `install(<Group>Module)` from the parent module. Tests depend on the
owning module's `main` (not its `testFixtures`) and install just `<Group>Module`. Make
any **interface** the test needs to override `Modules.override(...)` against `public`.
This is what PR 258950 did with `LimitsCalculatorModule`:

```kotlin
// backend-risk/src/main/.../LimitsCalculatorModule.kt
object LimitsCalculatorModule : InstallOnceModule() {
    override fun configure() {
        bind<InternationalBrickAndMortarSignUpLimitCalculator>()
            .to<RealInternationalBrickAndMortarSignUpLimitCalculator>()
        bind<NAMSignUpLimitCalculator>().to<RealNAMSignUpLimitCalculator>()
        bind<LimitsCalculator>().to<RealLimitsCalculator>()
    }
}

// backend-risk/src/main/.../BackendRiskModule.kt
override fun configure() {
    // ... other binds ...
    install(LimitsCalculatorModule)
}
```

**Option B — Relax `internal` on the impl class, bind inline.** Use this when there is a
single binding (no coherent group to extract) and you'd otherwise create a one-binding
sub-module for it. Make `RealFoo` `public class` with `@Inject internal constructor` —
the constructor stays `internal` (Detekt's `InjectableConstructorShouldBeInternal` rule
requires this on public injectable classes; Guice resolves it via reflection regardless),
and the class becomes referenceable from sibling-module tests that just write
`bind<Foo>().to<RealFoo>()` inline. PR 258950 used this for `RealAdminRobotCommenter`:

```kotlin
// backend-retailers/src/main/.../RealAdminRobotCommenter.kt
@Singleton
class RealAdminRobotCommenter @Inject internal constructor(
    private val robotUserProvider: RobotUserProvider,
) : AdminRobotCommenter { /* ... */ }
```

**Option C — let the resolver reach the `internal` impl.** When the test only needs the public
interface and never names `RealFoo`, no production change is needed: add the owning module's `main`
target to the component target's deps, and request the interface with
`withAdditionalDependencies(Foo::class)` (or let `withClassUnderTest` reach it). The resolver binds
the implementation only if it is the one candidate in the service-deps graph: when a `Fake*`,
`Noop*`, `Uncached*` or `InMemory*` `@Inject` impl is also in that graph (a testFixtures target
built with the service-deps processor) it binds that instead, and two such fakes leave the
interface strict-auto-mocked. A fixture that is only bound by a module doesn't count. Check the
`[InjectableAutoResolver]` log line for what it picked. On a component target that other
classes share, the new dep changes what the resolver binds for them too, so run the whole target
(`SKILL.md` §8).

Each option leaves production behavior unchanged, and all three are preferable to a test-only
module bridging the visibility seam.

## Don't make sweeping visibility changes "just to be safe"

Relax `internal` on the **specific** type the test needs to reference, nothing else.
Don't make a whole package public, and don't drop `internal` from helper classes the test
doesn't reach. The `@Inject internal constructor` shape is the one carve-out that keeps
the rest of the encapsulation intact.

## Endorsed: testFixtures bridge module + reused real-impl Test module

When the behavior you extract into a focused class (§7 mid-method extraction) has a 2-dep
constructor owned by the **same** module, a lightweight testFixtures bridge module in the owning
module is a natural fit — **provided** the bridged interface and its real impl both live in that
same module (no cross-module `internal` leak). Pair it with a reused real-impl `Test*Module` for
any collaborator that already wraps its own external seam:

> `RetailerAnnualSalesTestModule` (in `backend-retailers/testFixtures`) binds
> `RetailerAnnualSalesUtils -> RealRetailerAnnualSalesUtils`. The component test (in
> `backend-users`) installs this module alongside `TestMoneyChangerModule` (real `MoneyChanger`
>
> - `FakeConversionRateRetriever` for the XE rate external seam). All collaborators are real;
>   zero bespoke fakes.

This is consistent with Option A / Option B above if `RealRetailerAnnualSalesUtils` is made
`public class ... @Inject internal constructor(...)` (Option B). If it remains `internal class`,
the testFixtures module is the only path — but that is precisely the `Slim*BindingsModule`
anti-pattern warned against at the top of this file. **Prefer Option B** (relax visibility on
the specific impl) so the test can bind inline without a testFixtures bridge module.

> **Tension to flag for human review.** If the extracted class's key collaborator is `internal`
> and the test is in a different module, applying Option B is the endorsed path. A testFixtures
> bridge module is a workaround that reviewers will push back on; use it only when the
> visibility change is not safe (e.g. the impl has package-private state you don't want exposed)
> and document the reason.
