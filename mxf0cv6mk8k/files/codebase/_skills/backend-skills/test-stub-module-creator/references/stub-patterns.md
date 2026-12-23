# Stub class patterns

Pick the lightest pattern that lets the test pass.

## All throwingProxy (start here)

```kotlin
@Singleton
private class FakeSomeService @Inject constructor() :
    SomeService by throwingProxy<SomeService>()
```

Every method throws `NotImplementException` until a test demands otherwise.
This is the default — only escalate when triage says you need to.

## No-op for `Unit`-returning side-effect methods on hot paths

If a method is on a cross-cutting path (order submission, post-signup hooks,
admin actions) **and** is a fire-and-forget side effect — `Unit` return,
no caller branches on the result — a no-op is safer than throwing. Many
unrelated tests hit these and don't care about the side effect.

```kotlin
@Singleton
private class FakeOpenWithFaireRetailerUserNotificationManager @Inject constructor() :
    OpenWithFaireRetailerUserNotificationManager by throwingProxy<OpenWithFaireRetailerUserNotificationManager>() {

  override fun resolveNotification(
    session: WriteSession,
    retailerToken: Token<RETAILER>,
    alertBannerTypeToResolve: AlertBannerType,
  ) = Unit
}
```

The dividing line: **don't no-op a method tests are meant to exercise.**
Side-effect-only pass-throughs (`runIdvAndPostOrderReviewJob`,
`resolveNotification`, `confirmIdentity`, `sendIdvRequest` — fire emails /
queue jobs / write audit comments) are fair game. Domain-decision methods
(`blacklistRetailer`, `evaluateRule`, `submitIdentityVerificationRequest`)
are not — migrate those tests to `.addOverrideModules(TestFeatureNameModule)`
instead. See `failure-triage.md` for the heuristic.

## Boolean defaults

```kotlin
@Singleton
private class FakeAccessController @Inject constructor() :
    AccessController by throwingProxy<AccessController>() {

  override fun hasAccess(userId: String) = true
}
```

## Null / empty defaults

```kotlin
@Singleton
private class FakeDataService @Inject constructor() :
    DataService by throwingProxy<DataService>() {

  override fun getData(id: String): Data? = null
  override fun listData(): List<Data> = emptyList()
}
```

## Simple state (rare — prefer the real fake instead)

Only reach for this when a test really needs round-tripping through the stub
and you don't want to install the full `Test*Module`. A stateful stub must
implement `ResettableFake` so state does not leak between tests.

```kotlin
@Singleton
private class FakeCache @Inject constructor() :
    Cache by throwingProxy<Cache>(), ResettableFake {

  private val data = mutableMapOf<String, String>()

  override fun get(key: String) = data[key]
  override fun put(key: String, value: String) { data[key] = value }
  override fun reset() = data.clear()
}
```
