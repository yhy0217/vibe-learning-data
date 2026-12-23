---
name: braze-event-senders
description: Create and wire a new BrazeEventSender end-to-end on the comms-planner-braze-client framework, including a precondition that the target service binds a BrazeRecipientResolver, BrazeEventName, payload data classes, module binding, trigger call site, tests, and staging verification with Marketing Ops.
metadata:
  id: 39b7253c-6c51-4672-bba6-5a7c64fd53ec
  version: 6
  product_area: BRAZE
---

# Create a New BrazeEventSender

Use this skill when the request is to add a new Braze event and/or a new `BrazeEventSender`.

New senders are wired against the `com.faire.comms_planner.braze.eventsender`
framework (the `comms-planner-braze-client` project). Do **not** use the
deprecated monolith framework in `com.faire.backend.braze.eventsender` for new
senders — there is a separate `migrate-braze-event-sender` skill for moving
existing monolith senders over to comms-planner.

## When to use

Trigger this skill for requests like:

- "add a new Braze event"
- "create a BrazeEventSender"
- "send this email/event through Braze"
- "wire a new Braze event payload"

## Pre-flight inputs to confirm

Before implementation, confirm:

1. **Event name** (enum style, e.g. `TERMS_LIMIT_INCREASE`)
2. **Recipient type** (`Retailer`, `Retailer sub-user`, `Brand`, or raw email address)
3. **Owning module / target service** where the sender should live and where it
   should be installed (e.g., the monolith, `:retailers`, `:crm`,
   `:comms-planner`). This determines which `BrazeRecipientResolver` impl must
   already exist (see Step 0).
4. **Payload data contract** (what fields Marketing expects)
5. **Launch coordination owner** in Marketing Ops

<EXTREMELY-IMPORTANT>
If there is a launch date, contact `#marketing_ops` early so canvas logic can be configured in time.
</EXTREMELY-IMPORTANT>

## Repository source-of-truth files

- Event enum + event payload root:
  - `core/vendor/braze/braze-api/src/main/kotlin/com/faire/vendor/braze/BrazeClientData.kt`
- Braze sender framework (`comms-planner-braze-client`):
  - `comms-planner/comms-planner-braze/comms-planner-braze-client/src/main/kotlin/com/faire/comms_planner/braze/eventsender/BrazeEventSender.kt`
  - `comms-planner/comms-planner-braze/comms-planner-braze-client/src/main/kotlin/com/faire/comms_planner/braze/eventsender/BrazeEventConfiguration.kt`
  - `comms-planner/comms-planner-braze/comms-planner-braze-client/src/main/kotlin/com/faire/comms_planner/braze/eventsender/BrazeCompilationResult.kt`
  - `comms-planner/comms-planner-braze/comms-planner-braze-client/src/main/kotlin/com/faire/comms_planner/braze/eventsender/BrazeEventParameters.kt`
  - `comms-planner/comms-planner-braze/comms-planner-braze-client/src/main/kotlin/com/faire/comms_planner/braze/eventsender/BrazeRecipientResolver.kt`
  - `comms-planner/comms-planner-braze/comms-planner-braze-client/src/main/kotlin/com/faire/comms_planner/braze/eventsender/BrazeEventSenderModule.kt`
  - `comms-planner/comms-planner-braze/comms-planner-braze-client/src/main/kotlin/com/faire/comms_planner/braze/eventsender/SendBrazeEventRequest.kt`

## Step-by-step implementation

### 0) Verify the target service binds a `BrazeRecipientResolver` (precondition)

`BrazeEventSender` field-injects `BrazeRecipientResolver` to resolve a retailer
or brand into the `userToken`, `localeKey`, and `currencyLocaleKey` used by
every `compileAndSendFor*` call. The interface is defined here:

`comms-planner/comms-planner-braze/comms-planner-braze-client/src/main/kotlin/com/faire/comms_planner/braze/eventsender/BrazeRecipientResolver.kt`

If the target service does not bind a concrete implementation, Guice will fail
at startup (or, in some test setups, the first `compileAndSendForRetailer` /
`compileAndSendForBrand` call). You must verify a binding exists **before**
writing the sender.

How to verify:

1. Search the target service's `src/main/kotlin/**/*.kt` for an implementation:

   ```text
   Pattern: ": BrazeRecipientResolver"
   ```

2. Search the target service's module graph for the binding:

   ```text
   Pattern: "bind<BrazeRecipientResolver>"
   ```

Known passing services:

| Service               | Implementation                   | Bound by                                                                   |
| --------------------- | -------------------------------- | -------------------------------------------------------------------------- |
| Monolith (`backend/`) | `MonolithBrazeRecipientResolver` | `MonolithBrazeRecipientResolverModule` (installed by `BackendBrazeModule`) |
| `comms-planner`       | service-internal binding         | comms-planner app module                                                   |

**If no implementation is bound in the target service**, STOP. Do not proceed
with the rest of the skill, and do not create the implementation as part of
this skill — the recipient resolver is service-specific business logic (it
typically reads retailer/brand/user state from the service's own persistence)
and should be authored and reviewed independently.

Surface this to the user, then halt:

> The target service does not bind a `BrazeRecipientResolver`. Every
> `BrazeEventSender` requires one. Please create and bind a service-specific
> implementation first, then re-run this skill.
>
> References:
>
> - Interface: `comms-planner/comms-planner-braze/comms-planner-braze-client/src/main/kotlin/com/faire/comms_planner/braze/eventsender/BrazeRecipientResolver.kt`
> - Production reference impl: `backend/backend-braze/src/main/kotlin/com/faire/backend/braze/MonolithBrazeRecipientResolver.kt`
> - Module binding reference: `backend/backend-braze/src/main/kotlin/com/faire/backend/braze/MonolithBrazeRecipientResolverModule.kt`
> - Test fake reference: `comms-planner/src/integrationTest/kotlin/com/faire/comms_planner/braze/eventsender/TestBrazeRecipientResolver.kt`
>
> Skeleton to fill in (in the target service's `src/main/kotlin`):
>
> ```kotlin
> @Singleton
> class Real{Service}BrazeRecipientResolver @Inject constructor(
>     // service-specific data providers, e.g. retailer / brand / user queries
> ) : BrazeRecipientResolver {
>     override fun resolveForRetailer(retailerToken: Token<RETAILER>): RecipientData? {
>         // return null if owner cannot be resolved
>         TODO()
>     }
>
>     override fun resolveForRetailerUser(
>         retailerToken: Token<RETAILER>,
>         userToken: Token<USER>,
>     ): RecipientData = TODO()
>
>     override fun resolveForBrand(brandToken: Token<BRAND>): RecipientData? = TODO()
> }
> ```
>
> Binding (in a service module installed by the service's app module):
>
> ```kotlin
> object {Service}BrazeRecipientResolverModule : InstallOnceModule() {
>     override fun configure() {
>         bind<BrazeRecipientResolver>().to<Real{Service}BrazeRecipientResolver>()
>     }
> }
> ```
>
> Re-run this skill once the resolver is implemented and bound in the target
> service's module graph.

### 1) Add new event enum value

In `BrazeClientData.kt`, add your event under `enum class BrazeEventName`.

Rules:

- Use descriptive uppercase enum naming.
- Never rename/remove old enum values already in use unless doing explicit migration/deprecation work.
- Never use `BRAZE_EVENT_NAME_UNKNOWN`.

### 2) Add payload data class(es) in braze-api

Create/extend event-specific payload class(es) in:

- `core/vendor/braze/braze-api/src/main/kotlin/com/faire/vendor/braze/client_data/` (preferred for reusable payload models), and/or
- nested classes under `BrazeEventProperties` in `BrazeClientData.kt` when that matches existing pattern.

Then add a nullable field to `BrazeEventProperties`, defaulting to `null`.

Example pattern:

```kotlin
data class BrazeEventProperties(
    ...
    val yourEventData: YourEventData? = null,
    ...
)
```

### 3) Implement EventParameters + BrazeEventSender

In the feature module, add:

1. `internal data class YourEventParameters(...) : BrazeEventParameters`
2. `internal class YourBrazeEventSender : BrazeEventSender<YourEventParameters>()`

Use the comms-planner imports:

```kotlin
import com.faire.comms_planner.braze.eventsender.BrazeCompilationResult
import com.faire.comms_planner.braze.eventsender.BrazeEventParameters
import com.faire.comms_planner.braze.eventsender.BrazeEventSender
```

Implementation requirements:

- Sender class must be annotated with both `@Singleton` and `@TagProductArea(...)`.
- `BrazeEventConfiguration` enforces `@TagProductArea` presence at runtime.
- Implement `compile(...)` and return one of:
- `BrazeCompilationResult.Success(BrazeEventProperties(...))`
- `BrazeCompilationResult.Skip("expected skip reason")`
- `BrazeCompilationResult.Failure("unexpected failure reason")`

Guidance:

- Use `Skip` for expected, non-actionable conditions (eligibility not met, missing optional preconditions).
- Use `Failure` for unexpected conditions that should surface operationally.
- Keep DB reads in `compile` read-only and efficient; avoid external calls in transactions.

### 4) Bind event to sender in module

Install configuration in the owning Guice module (use the comms-planner
`BrazeEventConfiguration`):

```kotlin
import com.faire.comms_planner.braze.eventsender.BrazeEventConfiguration

install(
    BrazeEventConfiguration
        .builder<YourEventParameters>()
        .eventName(BrazeEventName.YOUR_EVENT_NAME)
        .senderClass<YourBrazeEventSender>()
        .buildModule(),
)
```

#### Module-graph requirements

The owning service must also install the framework module once (this binds the
empty `MapBinder`s, the `CompileAndSendToBrazeJob` SQS queue config, and the
`SendBrazeEventRequest` event publisher):

```kotlin
import com.faire.comms_planner.braze.eventsender.BrazeEventSenderModule

install(BrazeEventSenderModule())
```

- **Monolith**: already installed by `BackendBrazeModule` — no change needed.
- **Other services**: install in the service's app module (or a dedicated braze
  module installed by it). `BrazeEventSenderModule` is an `InstallOnceModule`,
  so installing it from multiple places is safe.

#### Build dependencies

Add the comms-planner-braze-client dependency to the owning module if not
already present.

Add to the `deps` of the `BUILD.bazel` target containing the sender / module:

```python
"//comms-planner/comms-planner-braze/comms-planner-braze-client/src/main/kotlin:comms_planner_braze_client",
```

Keep dependency entries sorted alphabetically (buildifier enforces this).

### 5) Trigger the event from business logic

Use the correct send method based on recipient:

- Retailer owner: `compileAndSendForRetailer(retailerToken, eventParameters)`
- Retailer sub-user: `compileAndSendForRetailer(retailerToken, eventParameters, subUserToken = ...)`
- Brand owner: `compileAndSendForBrand(brandToken, eventParameters)`
- Scheduled send: `compileAndScheduleSendForRetailer/Brand(...)`
- Email alias flows: `compileAndSendForEmailAddress(...)`

`BrazeEventSender` handles enqueueing and identity resolution; do not duplicate that logic at call sites.

## Testing requirements

### 6) Add/extend tests (required)

The comms-planner framework publishes a `SendBrazeEventRequest` to the event
bus rather than calling `BrazeClient` in-process. Tests assert against
`TestEventBus`, not `FakeBrazeClient`.

Required injections in the test class:

```kotlin
import com.faire.comms_planner.braze.eventsender.SendBrazeEventRequest
import com.faire.core.event.TestEventBus
import com.faire.vendor.braze.BrazeEventProperties
import com.google.gson.Gson

@Inject
private lateinit var testEventBus: TestEventBus

@Inject
private lateinit var gson: Gson
```

#### Monolith tests

Pick the test level with `kotlin-testing`; the class that calls
`compileAndSend*` usually gets a component test (`create-component-test`), not
an integration test. Either way the test needs the comms-planner framework
bindings (`BrazeEventSenderModule`, `BrazeRecipientResolver` →
`MonolithBrazeRecipientResolver`). `BackendBrazeModule` installs both; in an
integration test, add it to the rule:

```kotlin
import com.faire.backend.braze.BackendBrazeModule

val rule: FaireTestRule = FaireBackendTestRule.Builder()
    .extraModules(BackendBrazeModule)
    .build()
```

#### Non-monolith service tests

The service's test app module must already install `BrazeEventSenderModule()`
and bind a `BrazeRecipientResolver` (typically a service-local
`Test*BrazeRecipientResolver` fake — see
`comms-planner/src/integrationTest/kotlin/com/faire/comms_planner/braze/eventsender/TestBrazeRecipientResolver.kt`
for the canonical fake). The Step 0 precondition check covers the production
binding; tests need the test fake bound the same way.

Tests that need a `BrazeEventSender` bound but don't exercise Braze delivery can
bind the shared `FakeBrazeRecipientResolver` (`comms-planner-braze-client`
testFixtures) instead of a new fake.

#### Typical assertion pattern

1. Trigger sender path (`compileAndSend...`)
2. Run jobs (`@RunJobs` where needed)
3. Filter `TestEventBus` for `SendBrazeEventRequest`s of your `BrazeEventName`
4. Deserialize `propertiesJson` to assert on typed payload fields

```kotlin
val events = testEventBus.listPublishedEvents<SendBrazeEventRequest>()
    .filter { it.eventName == BrazeEventName.YOUR_EVENT_NAME }
assertThat(events).hasSize(1)
val properties = gson.fromJson(events.single().propertiesJson, BrazeEventProperties::class.java)
assertThat(properties.yourEventData!!.someField).isEqualTo(expectedValue)
```

For empty-event assertions (event was skipped / not sent):

```kotlin
assertThat(
    testEventBus.listPublishedEvents<SendBrazeEventRequest>()
        .filter { it.eventName == BrazeEventName.YOUR_EVENT_NAME },
).isEmpty()
```

Also test:

- happy path success
- expected skip path(s)
- failure path(s) where practical

If event payload includes translated/localized strings, add translation-focused assertions.

## Staging + Marketing Ops handoff

### 7) Make event visible in Braze staging

After code is deployed to staging, send the event to Braze staging test users so Marketing can build/validate canvas logic:

- Retailer test user: `u_mb94wvgpgk`
- Brand test user: `u_e2qpwmehnj`

Ways to trigger:

1. Staging Admin Braze Event Sender tool:
   `https://www.staging.faire.dev/admin2/eng/braze/event-sender`
2. Manual end-to-end trigger in staging app flows

Then confirm with `#marketing_ops` that event and properties are visible.

Note: Braze surfaces property names in snake_case.

## Monitoring after launch

Use the Braze health dashboard and normal launch monitors (XP, Datadog, alerts). Also coordinate with Marketing Ops for visual QA of real outbound emails.

## Validation checklist

- [ ] Target service binds a `BrazeRecipientResolver` implementation (Step 0 precondition met)
- [ ] `BrazeEventName` enum value added
- [ ] payload model added and referenced from `BrazeEventProperties`
- [ ] new `BrazeEventParameters` + `BrazeEventSender` added
- [ ] sender file imports `com.faire.comms_planner.braze.eventsender.BrazeEventSender` (not the monolith `com.faire.backend.braze.eventsender` package)
- [ ] sender annotated with `@TagProductArea` and `@Singleton`
- [ ] sender bound with comms-planner `BrazeEventConfiguration.builder<...>().buildModule()`
- [ ] owning service installs `BrazeEventSenderModule()` (already true for monolith via `BackendBrazeModule`)
- [ ] `comms-planner-braze-client` dependency present in `BUILD.bazel`, alphabetically sorted
- [ ] business logic calls correct `compileAndSend*` method
- [ ] tests assert via `TestEventBus.listPublishedEvents<SendBrazeEventRequest>()` (not `FakeBrazeClient`)
- [ ] monolith tests bind `BrazeEventSenderModule` and `MonolithBrazeRecipientResolver` (`BackendBrazeModule` installs both)
- [ ] staging test-user send completed and confirmed with `#marketing_ops`
