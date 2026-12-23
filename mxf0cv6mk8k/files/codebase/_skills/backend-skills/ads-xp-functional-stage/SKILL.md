---
name: ads-xp-functional-stage
description: >
  Use this skill when implementing an experiment (XP) that touches ads delivery, ads auction,
  ads slotting, ads bidding, or any part of the ads pipeline, AND where the treatment requires
  different logic or behaviour from the control — not just a different value. Trigger this 
  skill whenever a user says anything like "add an experiment to the ads scorer", 
  "implement XP treatment for bidding", "A/B test the auction algorithm",
  "experiment with a new slotting strategy", or similar — even if they don't use the word
  "functional stage". Do NOT trigger this skill when the only difference between control and
  treatment is a single numeric or boolean value (e.g., a multiplier, threshold, or flag).
paths:
  - ads-server/ads-serving/src/main/kotlin/**
  - core/core-adlib/src/main/kotlin/**
  - core/core-ads-slotting/src/main/kotlin/**
  - search/src/main/kotlin/com/faire/search/ads/**
metadata:
  product_area: ADS
  id: 67f3e09d-2125-44d4-9cdd-3008aa847e92
  version: 5
---

# Ads XP — Functional Stage Pattern

Experiments in the ads pipeline follow a strict **Open-Closed** implementation discipline:
production code that is already correct must not be changed to accommodate experiment branches.
All new XP logic lives in its own class; routing happens in a factory via a decorator. When the
XP concludes, cleanup is a simple class deletion — no surgery on live code.

---

## When to Use This Skill (and When Not To)

Use this skill when the **treatment requires meaningfully different behaviour** from the control
— a different algorithm, a new scoring model, alternative business logic, a different data
source, etc. The key signal is that you need a new class to express the treatment.

**Do NOT use this skill** when the only difference between control and treatment is a single
value — for example:

- A numeric multiplier or weight (e.g., `bidMultiplier = 1.2` vs `1.0`)
- A threshold or limit (e.g., `maxCandidates = 50` vs `100`)

For these cases, no new class is needed. A value in the auction score, bid, or GSP price is a
formula component gated in `AdsFormulaComponentRegistry`: follow `ads-formula-component-multiplier`.
For any other value, the existing stage's factory reads it from an `ExperimentSetting` or
`FeatureToggleSetting` once per request and passes it to the stage; never read settings per
candidate inside `process()`.

Only reach for the functional-stage routing pattern when you genuinely need two separate
implementations to co-exist.

---

## Core Vocabulary

| Term                                        | What it is                                                                                         |
| ------------------------------------------- | -------------------------------------------------------------------------------------------------- |
| `FunctionalStage<I, O>`                     | Single-operation contract: `fun process(input: I): O`                                              |
| `FunctionalStageContext`                    | Mutable map of request-level metadata; passed to constructors, not to `process()`                  |
| `ViewportExperimentFunctionalStageRouter`   | Default ads XP decorator: routes on a viewport setting that the client assigns on grid view        |
| `AdsViewportAssignmentCollector`            | Request-scoped collector of the viewport settings the viewport router used                         |
| `AdsBackendExperimentFunctionalStageRouter` | Routes on a retailer `ExperimentSetting` and assigns it in the backend; speed or latency work only |
| `FeatureToggleFunctionalStageRouter`        | Same idea, but for a `FeatureToggleSetting`                                                        |
| `AdsSurfaceFunctionalStageRouter`           | Decorator that dispatches by `AdsSurface`                                                          |
| Factory                                     | `@Singleton` class whose `create(context)` method assembles and returns a wired stage tree         |

---

## Step-by-Step Workflow

### 1. Identify the stage to experiment on

Find the stage whose behaviour you want to vary. It must already implement
`FunctionalStage<I, O>`. If it doesn't, migrate it first (see §Migrating Existing Code below).

Note its **Input** and **Output** types. They are usually nested data classes declared inside
the stage's companion class or abstract base, e.g.:

```kotlin
abstract class AuctionScorer : FunctionalStage<AuctionScorer.Input, AuctionScorer.Output> {
    data class Input(val candidates: List<AdsAuctionCandidateData>, ...)
    data class Output(val scores: Map<String, Double>, ...)
}
```

If Input or Output are plain primitives you don't need to define new types. Otherwise, declare
them as `data class` inside an interface or abstract class that extends `FunctionalStage`. This
ensures every implementation shares the same contract and the router types unambiguously.

### 2. Write the treatment class — in its own file

Create a new Kotlin file for the treatment implementation. **Do not add `if (inExperiment)`
branches to the existing control class.**

```kotlin
// NEW FILE: MyNewAuctionScorer.kt
@Singleton
internal class MyNewAuctionScorer @Inject internal constructor(
    private val someDependency: SomeDependency,
) : FunctionalStage<AuctionScorer.Input, AuctionScorer.Output> {
    override fun process(input: AuctionScorer.Input): AuctionScorer.Output {
        // treatment logic
    }
}
```

- Keep the treatment class `internal` unless consumed outside its module.
- Inject all dependencies via constructor; the outer factory receives the treatment instance
  through its own `@Inject` constructor.

### 3. Wire the experiment router in the factory

The factory is the _only_ place where the control and treatment are aware of each other.

```kotlin
@Singleton
internal class AdsScorerFactory @Inject internal constructor(
    private val settings: Settings,
    private val adsViewportAssignmentCollector: AdsViewportAssignmentCollector,
    private val pCtrPCtoTCpaAuctionScorerFactory: PCtrPCtoTCpaAuctionScorer.Factory, // existing control
    private val myNewScorer: MyNewAuctionScorer,                                       // new treatment
) {
    fun create(
        adsFormulaComponentRegistry: AdsFormulaComponentRegistry,
        context: FunctionalStageContext,
    ): FunctionalStage<AuctionScorer.Input, AuctionScorer.Output> {
        return ViewportExperimentFunctionalStageRouter(
            settings = settings,
            viewportSetting = ADS_MY_NEW_SCORER_VP_XP_261201,  // ExperimentSetting<Boolean, RetailerSessionData>
            context = context,
            adsViewportAssignmentCollector = adsViewportAssignmentCollector,
            control = pCtrPCtoTCpaAuctionScorerFactory.create(adsFormulaComponentRegistry),
            treatment = myNewScorer,
        )
    }
}
```

Today `AdsScorerFactory.create` takes only the formula registry and returns
`PCtrPCtoTCpaAuctionScorer` with no routing: per-surface behavior lives in formula components.
Adding a router there means passing it the orchestration's `FunctionalStageContext` too.

If a factory already returns a composed tree (for example a surface router wrapping
experiment routers), insert the new experiment router at the appropriate level:

```kotlin
// Insert experiment router between the scorer and the surface router
val searchScorer = ViewportExperimentFunctionalStageRouter(
    settings = settings,
    viewportSetting = ADS_MY_NEW_SCORER_VP_XP_261201,
    context = context,
    adsViewportAssignmentCollector = adsViewportAssignmentCollector,
    control = existingSearchScorer,
    treatment = myNewScorer,
)
// Then pass searchScorer into the existing AdsSurfaceFunctionalStageRouter as before
```

### 4. Choose the right routing decorator

| Setting type                                                               | Decorator                                   |
| -------------------------------------------------------------------------- | ------------------------------------------- |
| `ExperimentSetting<Boolean, RetailerSessionData>` (viewport, default)      | `ViewportExperimentFunctionalStageRouter`   |
| `ExperimentSetting<Boolean, Token<RETAILER>>` (speed or latency work only) | `AdsBackendExperimentFunctionalStageRouter` |
| `FeatureToggleSetting<Boolean, T>`                                         | `FeatureToggleFunctionalStageRouter`        |
| `ConfigurationSetting<Boolean, Unit>`                                      | `ConfigurationSettingFunctionalStageRouter` |
| Custom boolean in context                                                  | `BooleanContextFunctionalStageRouter`       |

For ads XPs whose treatment changes behavior, use `ViewportExperimentFunctionalStageRouter`
(see §Viewport experiment router). Use `AdsBackendExperimentFunctionalStageRouter` only for
speed or latency work, where the backend must assign the XP itself (see §Ads backend experiment
router).

### Ads backend experiment router

`AdsBackendExperimentFunctionalStageRouter` (`com.faire.core.adlib.backendassignment`) takes an
`ExperimentSetting<Boolean, Token<RETAILER>>` (`SettingIdentifierType.RetailerToken`) and
assigns it in the backend with the retailer token from
`AdsFunctionalStageContextKeys.RETAILER_TOKEN_CONTEXT_KEY`. Shadow auctions and holdout
retailers already get control, and the setting is not read or assigned for them, so callers
must not check them. Insert the same context keys as for the viewport router (see the
**Context** bullet below).

### Viewport experiment router

`ViewportExperimentFunctionalStageRouter` (`com.faire.core.adlib.viewportassignment`) uses one
viewport setting. There is no backend setting. It works in search and in ads-server.

```kotlin
val ADS_MY_NEW_SCORER_VP_XP_261201: ExperimentSetting<Boolean, RetailerSessionData> by experiment(
    identifierType = SettingIdentifierType.RetailerTokenInSession,
    docs = "Viewport XP for the new scorer. The client assigns it on grid view when ads are shown.",
    defaultValue = false,
    defaultTestValue = false,
    notifyAfter = "2027-03-01",
    exposeToPages = exposeToPages(SettingValueVisibility.PUBLIC),
)
```

- **Setting.** `ExperimentSetting<Boolean, RetailerSessionData>` with
  `SettingIdentifierType.RetailerTokenInSession` and
  `exposeToPages(SettingValueVisibility.PUBLIC)`. Boolean arms only. The router throws when it
  is built if the setting is not `PUBLIC`.
- **Routing.** The router reads the arm for the retailer token without assigning it, and
  adds the setting to `AdsViewportAssignmentCollector`. The client assigns it on grid view only
  when ads are shown.
- **Holdout and shadow.** Holdout retailers and shadow auctions get control. The setting is not
  read, registered or assigned for them, so callers never check holdout.
- **Context.** Insert `AdsFunctionalStageContextKeys.RETAILER_TOKEN_CONTEXT_KEY` (a missing key
  throws). Where a shadow path exists, also insert
  `AdsFunctionalStageContextKeys.SHADOW_AUCTION_MODE_CONTEXT_KEY` (a missing key is not shadow).
- **Factory.** Inject `AdsViewportAssignmentCollector` into the factory and pass it to
  the router.
- **ads-server.** ads-server returns the registered setting names to search, which resolves
  them by name. A viewport setting used in ads-server must be in a settings collection that
  search also loads, or search skips it and logs
  `Viewport setting from ads-server not resolved`.

### 5. Ensure the identifier key is in the context

Wherever the `FunctionalStageContext` is constructed and populated — typically in the
orchestration class that calls the factory — ensure the identifier key is inserted before
`factory.create(context)` is called. The ads auction orchestrations in ads-server already insert
the retailer token and the shadow flag. If your experiment needs a new identifier (e.g., brand
token, for a feature toggle router), add it there:

```kotlin
val context = FunctionalStageContext()
context.insert(AdsFunctionalStageContextKeys.RETAILER_TOKEN_CONTEXT_KEY, retailerToken)
// Add your key if it isn't already present:
context.insert(MyFactory.MY_IDENTIFIER_CONTEXT_KEY, myIdentifier)
```

Shared ads keys live in `AdsFunctionalStageContextKeys` (`core-adlib`). Declare a new key as a
`const val` in the factory's companion object so there is one canonical source of truth:

```kotlin
companion object {
    const val MY_IDENTIFIER_CONTEXT_KEY = "my_identifier"
}
```

---

## Migrating Existing Code to FunctionalStage

If the piece of logic under experiment is not yet a `FunctionalStage`:

1. **Define the interface** — create an abstract class or interface that extends
   `FunctionalStage<MyStage.Input, MyStage.Output>` with `Input`/`Output` nested data classes.
2. **Move existing logic** — rename the existing class (or extract it) to `MyStageDefault` (or
   a descriptive name) and make it extend/implement the new interface. Keep the logic identical.
3. **Create or update a factory** — write a simple factory class that `create(context)` returns
   the default implementation. This is the insertion point for future XP routers.
4. **Update the caller** — in the orchestration, replace the direct dependency on the old class
   with a call to `factory.create(context)`.

The goal is that this migration produces zero behavioural change; it's purely structural.

---

## If a Factory Doesn't Exist Yet

Create one:

```kotlin
@Singleton
internal class MyStageFactory @Inject internal constructor(
    private val defaultImpl: MyStageDefault,
) {
    fun create(context: FunctionalStageContext): FunctionalStage<MyStage.Input, MyStage.Output> {
        return defaultImpl  // routing decorators added as XPs are introduced
    }
}
```

Factories are `@Singleton`; the `FunctionalStage` they _create_ per request is not.

---

## XP Cleanup

When the XP concludes:

- **Treatment wins**: delete the control class, unwrap the router in the factory, make the
  treatment the direct return value (or rename it to the canonical name).
- **Control wins**: delete the treatment class and the router; factory returns the control as
  before.
- Delete the setting (for the viewport router, the viewport `ExperimentSetting`) and any
  context keys that are no longer needed. The collector and the client need no change.

No modifications to surviving production classes are needed.

---

## Full Worked Example (Scorer XP)

```example
ads-serving/
  scoring/
    AuctionScorer.kt            ← abstract base with Input/Output (unchanged)
    PCtrPCtoTCpaAuctionScorer.kt ← existing control (unchanged)
    MyNewAuctionScorer.kt       ← NEW treatment class
    AdsScorerFactory.kt         ← updated: injects AdsViewportAssignmentCollector,
                                  wires ViewportExperimentFunctionalStageRouter
```

`AdsScorerFactory.create(adsFormulaComponentRegistry, context)` returns:

```example
AdsSurfaceFunctionalStageRouter
  SEARCH → ViewportExperimentFunctionalStageRouter(viewportSetting=ADS_MY_NEW_SCORER_VP_XP_261201)
              control   = PCvrTCpaAuctionScorer
              treatment = PCtrPCtoTCpaAuctionScorer
  default → PCvrTCpaAuctionScorer
```

The orchestration inserts `AdsFunctionalStageContextKeys.RETAILER_TOKEN_CONTEXT_KEY`, the
shadow flag and `ads_surface` into the context. Holdout and shadow traffic get the control
scorer. ads-server returns `ADS_MY_NEW_SCORER_VP_XP_261201` to search, and the client assigns
it on grid view when ads are shown. Neither scorer class knows about the other, nor about the
experiment.

---

## Checklist

- [ ] Existing control class is **not modified**
- [ ] Treatment lives in its own file and class
- [ ] Input/Output types are shared (defined on the interface/abstract base)
- [ ] Routing is done exclusively in the factory via a decorator
- [ ] Behavior XPs use `ViewportExperimentFunctionalStageRouter`;
      `AdsBackendExperimentFunctionalStageRouter` only for speed or latency work
- [ ] Viewport setting is `ExperimentSetting<Boolean, RetailerSessionData>`,
      `RetailerTokenInSession`, `exposeToPages(SettingValueVisibility.PUBLIC)`
- [ ] No holdout check in the caller; the router handles holdout and shadow traffic
- [ ] `AdsViewportAssignmentCollector` is injected into the factory
- [ ] A viewport setting used in ads-server is in a settings collection that search also loads
- [ ] New context keys are declared as `const val`; shared ads keys come from
      `AdsFunctionalStageContextKeys`
- [ ] Keys are inserted into `FunctionalStageContext` before the factory is called
- [ ] XP cleanup path is clear: delete treatment class + setting, remove router from factory
