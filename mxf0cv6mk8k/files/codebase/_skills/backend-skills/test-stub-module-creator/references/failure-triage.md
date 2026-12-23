# Failure triage

When you flip the default to the stub and run tests, classify each failure
using the decision tree below.

## Decision tree

```text
Test fails
    │
    ├─► NotImplementException from throwingProxy
    │       │
    │       └─► Add a minimal default return to the stub class
    │           (null, emptyList(), true, Unit, ...). Re-run.
    │
    ├─► Missing endpoint / service-not-bound errors
    │       │
    │       └─► The test exercises behaviour the stub deliberately omits.
    │           Add `.addOverrideModules(TestFeatureNameModule)` (or
    │           `.withRealIdv()`-style helper) to the test rule.
    │
    └─► Guice [BindingAlreadySet] / duplicate binding
            │
            ├─► A sibling module already binds this interface
            │       └─► Drop the stub binding; let the sibling own it.
            │
            └─► Stub binds a different target than the real module
                    └─► Match the real binding's target, or remove the stub
                        binding entirely.
```

## Failure type 1: NotImplementException

```text
com.faire.api.NotImplementException: ReturnOrderManager.getReturnOrderStatus not implemented
```

There are two valid responses here. Pick by **what the failing test is
testing**, not just by the stack trace:

### a. Test isn't exercising the stubbed feature → add a minimal default

If the test is unrelated to the stubbed feature and the stub method is a
side-effect-only pass-through (returns `Unit`, queues a job, fires a
notification, sends an email), add a minimal default to the stub. Examples
of methods that fit: `OpenWithFaireRetailerUserNotificationManager.resolveNotification`
called from every `DbOrderFactory.create`, or
`RetailerIdvAndOrderReviewService.runIdvAndPostOrderReviewJob` called from
`OrderSubmitter`. Many unrelated tests transitively hit these on order
submission, signup, etc.; making them no-op is the right floor.

```kotlin
@Singleton
private class FakeReturnOrderManager @Inject constructor() :
    ReturnOrderManager by throwingProxy<ReturnOrderManager>() {

  override fun getReturnOrderStatus(id: String): ReturnOrderStatus? = null
}
```

### b. Test _is_ exercising the stubbed feature → migrate the test, not the stub

If the failing method is something the test asserts on — or the test
inspects the state the method changed, or branches on the value the method
returned — don't paper over it. Migrate that test to
`.addOverrideModules(TestFeatureNameModule)` (or the project's existing
helper, e.g. `.withRealIdv()`). A no-op default would just hide the bug.

> Whether a method like `submitIdentityVerificationRequest` or
> `blacklistRetailer` belongs in the no-op pile depends on who's calling
> it. A retailer-onboarding test that submits an IDV request and asserts
> on the resulting state needs the real module. A test on an unrelated
> system that happens to flow through IDV submission as a setup step
> doesn't — a no-op is fine there. The method name doesn't decide; the
> test's assertions do.

### Heuristic

Pick the row by **the failing test's relationship to the stubbed method**,
not just the method's signature:

| Failing test's relationship to the stubbed method                                                        | Default action                                                                                                |
| -------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------- |
| Test doesn't inspect or branch on its effect; the method is `Unit`-returning side effect on a hot path   | No-op default in the stub                                                                                     |
| Test reads a value the method returns but doesn't assert on _which_ value (just needs _some_ value back) | Minimal default (`true`, `null`, `emptyList()`) — verify it doesn't accidentally change branching             |
| Test asserts on the state the method changed, or branches on its return value                            | Don't default — migrate the test                                                                              |
| You can't tell quickly                                                                                   | Read the failing test. If `assertThat(...)` references the stubbed method's effect, it needs the test module. |

## Failure type 2: missing endpoint or service binding

```text
Could not find endpoint: POST /api/return-orders
```

```text
No implementation for SomeInternalService was bound
```

**Action**: this test actually exercises the stubbed behaviour. Add the test
fakes back via the test rule:

```kotlin
@get:Rule
val rule: FaireTestRule = FaireBackendTestRule.Builder()
    .addOverrideModules(TestFeatureNameModule)
    .build()
```

Use `Test*Module` if one exists (it usually layers fakes over the real module
without dragging in external services). Fall back to the real production
module only when no test module exists or you specifically need production
wiring.

### Missing database entities

If Guice complains about a `Db*` entity, look for the `AbstractEntitiesModule`
block in the original module and copy only the entities Guice actually needs.
Don't preemptively register the full set.

```kotlin
object FakeBackendReturnOrdersModule : InstallOnceModule() {
  override fun configure() {
    bind<ReturnOrderManager>().to<FakeReturnOrderManager>()

    install(object : AbstractEntitiesModule() {
      override val entities: Set<KClass<out DbEntity>> = setOf(
          DbReturnOrder::class,
      )
    })
  }
}
```

## Failure type 3: duplicate binding

```text
[Guice/BindingAlreadySet]: BusinessIdentifierService was bound multiple times.
```

This means another module installed under the test injector already binds the
same interface. Two common causes:

- A sibling module of the one you're stubbing (e.g. `BackendRiskModule`
  installs `BusinessIdentifierModule`) binds the same interface as your
  stub. Guice 4+ deduplicates _identical_ bindings (same key + same target),
  so the original real module didn't conflict — but your stub points at a
  different target, so it does.
- A multibinder elsewhere also adds to the set.

**Action**: drop the binding from the stub and let the sibling module own it.
Add a comment explaining why it's deliberately absent.

## Validation strategy

1. **Update directly-related tests first**. Search for tests that exercise
   the stubbed feature (same package, same domain keywords) and add
   `.addOverrideModules(TestFeatureNameModule)` proactively.
2. **Run 3 unrelated tests** from different domains. If they all pass, the
   stub is probably good enough.
3. **If you hit a NotImplementException** on an unrelated test, add a minimal
   default and re-run.
4. **If you hit a missing-endpoint error** on an unrelated test, that test
   actually needs the real module — update its rule and pick another
   unrelated test.
5. **After 3 unrelated tests pass**, run a broader sample (5–10 more from
   different domains).
6. **CI is your friend.** Once local sampling looks clean, push and let the
   full suite surface the long tail.
