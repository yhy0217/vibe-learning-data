# Hoisting anonymous and factory-built modules

This is the single biggest blocker in practice, and it fails _silently_.
`FaireBackendTestRule.Builder.injectorFingerprint()` and
`BackendComponentTestRule.Builder.preResolutionFingerprint()` both return **null** as soon as one
user-supplied module fails `StatelessModuleValidator.isProvablyStateless`. A null fingerprint sends
the class to the `key=class:` cache, so it shares with nobody — no warning, no error, and the
annotation still compiles. `isProvablyStateless` returns false for an anonymous class, for a
factory-built instance (`EventPublisherModule.create<T>()`, `Modules.override(A).with(B)`), and for
any named class with a non-default constructor or an instance field anywhere below `AbstractModule` /
`PrivateModule`.

**The anonymous-class rejection is base-class agnostic.** The check is a bare
`if (moduleClass.isAnonymousClass) return false`, which runs before the validator looks at the
hierarchy at all — so `object : AbstractModule() { ... }`, `object : InstallOnceModule() { ... }`, and
`object : PrivateModule() { ... }` block sharing exactly as `object : KAbstractModule() { ... }` does,
whether or not the block captures anything. Searching for one base class in particular is the easiest
way to leave a class silently on per-class caching.

Across the repo's component tests, **inline anonymous modules block sharing far more often** than
factory calls, `Modules.override(...)`, or module constructors taking arguments. Anonymous blocks are
where the conversion effort goes; find them before you scope the cohort:

```bash
rg --files --glob '**/src/componentTest/**/*Test.kt' \
  | xargs rg -l -e 'BackendComponentTestRule' -e 'FaireBackendTestRule' \
  | xargs rg -n -e 'object\s*:\s*\w*Module\b' -e 'Modules\.override\(' -e '\.create<'
```

The middle stage matters: only these two builders fingerprint, and the `@MiskTestModule` tests that
share the `componentTest` source set are full of `object : InstallOnceModule()` blocks that never
reach `StatelessModuleValidator`. The pipeline is a strict superset of the old
`KAbstractModule`-only pattern (it loses no `KAbstractModule` hit) and also surfaces test classes
that use `InstallOnceModule`, `ActionScopedProviderModule`, and plain `AbstractModule` blocks. One of
them is
`backend/backend-okta-sso/src/componentTest/kotlin/com/faire/okta/OktaSessionStateValidatorComponentTest.kt`,
which passes `object : AbstractModule() { ... }` to `BackendComponentTestRule.Builder.addModules` and
was invisible to the narrower search.

**Read the hits; the count is a reading list, not an answer.** Lines exceed classes because a hoisted
block often nests another anonymous module inside it, and the search still under-matches in two ways
the prose above calls out but the regex cannot see:

- `.create<` only catches _generic_ factory calls. A non-generic `SomeModule.create(...)` or
  `.build()` factory blocks sharing identically and matches nothing here.
- A named module with constructor parameters matches nothing here either, and the call site can hide
  it. `FakeAmazonDynamoDbModule()` reads as argument-free, but the class is
  `FakeAmazonDynamoDbModule(private val useRealDynamo: Boolean = false)`: the defaulted parameter
  makes Kotlin emit a second, synthetic constructor, so `hasOnlyDefaultConstructor` is false — and the
  `private val` is an instance field besides. Empty parentheses at the call site prove nothing; open
  the class.

So once a cohort is scoped, read each `addModules(...)` chain in full rather than trusting the grep
to have found every blocker.

The transform is mechanical: cut the block into an `internal object` in its own file in the same
package and name it in `modules`. From the `com.faire.retailers` conversion — 13
`BackendComponentTestRule` classes in
`backend/backend-retailers/src/componentTest/kotlin/com/faire/retailers/` — before:

```kotlin
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .addModules(
            BackendDbInfraTestModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<BrazeEmailSubscriptionManager>().toInstance(mockk(relaxed = true))
                    bind<EmailUnsubscriber>().to<RealEmailUnsubscriber>()
                    bind<EmailUnsubscriberService>().to<TestEmailUnsubscriberService>()
                }
            },
        )
        .withClassUnderTest(RealRetailerMarketingEmailUnsubscribeChecker::class)
```

after — a new `RetailerMarketingEmailUnsubscribeTestModule.kt` holding the same bindings verbatim:

```kotlin
internal object RetailerMarketingEmailUnsubscribeTestModule : KAbstractModule() {
    override fun configure() {
        bind<BrazeEmailSubscriptionManager>().toInstance(mockk(relaxed = true))
        bind<EmailUnsubscriber>().to<RealEmailUnsubscriber>()
        bind<EmailUnsubscriberService>().to<TestEmailUnsubscriberService>()
    }
}
```

and the test class naming it in the annotation, with the builder collapsed to
`.withSharedFixture(RetailersTestFixture)`. A factory call takes the same wrapper with the call
moved inside `configure()` — `.addModules(EventPublisherModule.create<RetailerSignUpEvent>())`
became:

```kotlin
internal object RetailerSignUpEventPublisherTestModule : KAbstractModule() {
    override fun configure() {
        install(EventPublisherModule.create<RetailerSignUpEvent>())
    }
}
```

That single package needed four such hoists (`FakeBackendEmployeesTestModule`,
`RetailerCategoriesServiceTestModule`, `RetailerMarketingEmailUnsubscribeTestModule`,
`RetailerSignUpEventPublisherTestModule`). A package that size routinely needs several — budget for
the new files rather than treating them as scope creep, and put each one next to the tests that use
it, not in `testFixtures`, unless another package needs it too.

**When not to hoist.** Two shapes are not hoistable and must not be forced. First, a module that
closes over per-test state — a `mockk()` held in a test-class field, a value computed in `@Before`,
a per-class clock or seed — is not stateless in any form, and lifting it to an `object` would share
that state across every class in the cohort. Second, a module whose constructor arguments differ per
class is a different configuration, not a shared one; hardcoding one class's arguments into an
`object` silently changes the other class's bindings. In both cases leave that class out of the
cohort: it keeps its own injector and the rest of the package still converges. Partial sharing is
the correct outcome, not a failed conversion — say so in the PR and name the excluded classes.
