---
name: ads-formula-component-multiplier
description: Adds an ads auction multiplier, boost, or penalty as a formula component. Use when changing how ads-server scores, bids on, or prices ad candidates.
paths:
  - ads-server/ads-serving/src/*/kotlin/com/faire/ads_server/auctions/formula_components/**
  - ads-server/ads-serving/src/*/kotlin/com/faire/ads_server/auctions/scoring/**
  - ads-server/ads-serving/src/*/kotlin/com/faire/ads_server/auctions/bidding/**
  - ads-server/ads-serving/src/*/kotlin/com/faire/ads_server/pricing/AdsGspPrice*.kt
  - core/core-formula-dsl/**
metadata:
  product_area: ADS
  id: a6761266-ec1f-47c7-94c7-c6dd30977afa
  version: 5
---

# Adding an Ads Multiplier via the Formula Component Framework

Every number that scales or shifts an ads auction score, bid, or GSP price is a **formula
component**: a named node the auction resolves per candidate and splices into an `Expression`
AST. The AST — not just the final number — is persisted with the bid and later re-evaluated
when pricing the impression, so a component's _name_ is a wire contract and its placement in
the formula decides whether advertisers get charged for it.

All code lives in
`ads-server/ads-serving/src/main/kotlin/com/faire/ads_server/auctions/formula_components/`;
the DSL it builds on is in
`core/core-formula-dsl/src/main/kotlin/com/faire/core/formula_dsl/`.

## When this applies

Any ask that changes a number in the auction score, bid, or GSP price is a formula component
change, including asks phrased as plain business logic ("brands in category Y should bid
1.2x", "penalize low-relevance ads") and migrations of a multiplier search-service currently
computes on the wire.

Not this skill:

- Non-ads ranking multipliers.
- Ads slotting or retrieval changes that never touch the auction score or bid formula.
- An experiment whose treatment needs a different algorithm rather than a different value —
  that is `ads-xp-functional-stage`. A treatment that only changes a component's value is
  still this skill, gated per Step 5.

## The six invariants

1. **Apply exactly once.** A multiplier baked into the auction score must be divided back out
   of the GSP price formula (and an additive penalty needs the matching premium term), or the
   advertiser pays for the boost twice.
2. **Neutral, never absent.** A gated-off or non-applicable component still resolves — to
   `1.0` for multiplicative components (`AdsNoOpFormulaComponentResolver`) and `0.0` for
   additive ones (`AdsAdditiveNoOpFormulaComponentResolver`). Components are never omitted
   from the formula conditionally.
3. **Per-request work goes in the `Factory`, per-candidate work in `process()`.** The registry
   is built once per request; `process()` runs once per candidate. Settings reads, cache
   lookups, and batch reads belong in the factory.
4. **Routing is a registry concern.** Feature gates, surface gates, and experiment assignment
   live in `AdsFormulaComponentRegistry.Factory`, never inside a resolver's `process()`.
5. **`AdsFormulaComponentName.value` is persisted.** Formulas sit in Dynamo between the auction
   and the impression charge. Never rename or reuse an existing value; pricing code reads
   constants back by that exact string.
6. **Evaluation must price both formula versions.** The auction writes the formula; pricing
   evaluates it days later, on a possibly different build. Every change has to keep the old
   shape priceable — see "Backward compatibility on the evaluation side" below.

## Step 1 — Decide the shape before writing code

| Question                           | Consequence                                                                                                                                                                                                                        |
| ---------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Multiplicative or additive?        | Picks the neutral value (`1.0` vs `0.0`) and the no-op resolver used as the `off` branch.                                                                                                                                          |
| Auction score, bid, or both?       | Auction-score components go in `PCtrPCtoTCpaAuctionScorer.getAuctionScoreFormula`; bid components in `AdsPctoTcpaBidCalculator.getBidFormula`. A component may appear in both.                                                     |
| Should advertisers pay for it?     | If it is in the auction score and should **not** raise the charge, divide it out in `getGspPriceFormula`.                                                                                                                          |
| Does the value vary per candidate? | Yes → resolver state + `input.candidate`. No → still a component, but the factory computes the value once.                                                                                                                         |
| Constant or sub-expression?        | Most multipliers are `Expression.Constant`. Emit a subtree only when a per-candidate variable must stay visible in the persisted formula (see `AdsIrrelevancePenaltyFormulaComponentResolver` and its `RELEVANCE_SCORE` variable). |
| How does it roll out?              | A `FeatureToggleSetting` gate (migrations, launches) or an `ExperimentSetting` (measurement).                                                                                                                                      |

## Step 2 — Add the settings

New multiplier values and their gates go in
`core/core-ads-server/core-ads-server-settings/src/main/kotlin/com/faire/ads_server/AdsAuctionSetting.kt`
(scoring-model multipliers live in `AdsScoringSetting.kt`). Follow
[faire-settings-backend](../faire-settings-backend/SKILL.md) for definition and FSL rules; follow the existing ads naming — `ADS_<FEATURE>_MULTIPLIER` for the value and
`ADS_<FEATURE>_260428`-style dated names for gates. Document the lookup contract in `docs`, as
`CROSS_REGION_AUCTION_SCORE_MULTIPLIERS` does.

## Step 3 — Add the component name

```kotlin
// AdsFormulaComponentName.kt — keep entries alphabetical
internal enum class AdsFormulaComponentName(val value: String) {
    ...
    MY_NEW_MULTIPLIER("myNewMultiplier"),
}
```

Use camelCase for `value`. (`no_op` is legacy; do not copy it.)

## Step 4 — Write the resolver

One file per component, named `Ads<Feature>FormulaComponentResolver.kt`. The resolver is
`internal` with an `internal constructor`; the nested `Factory` is the `@Singleton` `@Inject`
seam.

```kotlin
/**
 * Applies [multiplier] to candidates that <condition>; everything else resolves to the
 * neutral `1.0`. Built once per request by [Factory], which reads the multiplier once
 * rather than once per candidate.
 */
internal class AdsMyNewMultiplierFormulaComponentResolver internal constructor(
    private val multiplier: Double,
) : AdsFormulaComponentResolver {
    override fun process(input: AdsFormulaComponentResolver.Input): Expression {
        val value = if (isApplicable(input.candidate)) multiplier else 1.0
        return Expression.Constant(value = value, name = input.name.value)
    }

    @Singleton
    internal class Factory @Inject internal constructor(
        private val settings: Settings,
    ) : AdsFormulaComponentResolverFactory {
        override fun process(input: AdsFormulaComponentResolverFactory.Input): AdsFormulaComponentResolver {
            return AdsMyNewMultiplierFormulaComponentResolver(
                multiplier = settings.get(ADS_MY_NEW_MULTIPLIER),
            )
        }
    }
}
```

`AdsFormulaComponentResolverFactory.Input` gives the factory `brandTokens`, `retailerToken`,
`adsSurface`, `retailerStoreType`, and `retailerCountry`. `AdsFormulaComponentResolver.Input`
gives `process()` the component `name` and the `AdsAuctionCandidateData`.

Always name the constant `input.name.value` — that is how pricing and logging read it back.

Reference implementations, closest first:

- **Value from a settings table, keyed on candidate attribute** —
  `AdsCrossRegionMultiplierFormulaComponentResolver`
- **Value from a per-surface / per-segment settings matrix** —
  `AdsPctrAuctionScoreMultiplierFormulaComponentResolver`
- **Needs an injected cache, fetched lazily for all brands at once** —
  `AdsPreferredStoreTypeFormulaComponentResolver`
- **One resolver serving several component names** —
  `AdsEuModelMultiplierFormulaComponentResolver` (switches on `input.name`)
- **Additive penalty that emits a subtree, not a constant** —
  `AdsIrrelevancePenaltyFormulaComponentResolver`

## Step 5 — Register and route it

In `AdsFormulaComponentRegistry`:

1. Add a constructor parameter `myNewMultiplierResolver: FunctionalStage<AdsFormulaComponentResolver.Input, Expression>`.
2. Map it in `resolvers`: `AdsFormulaComponentName.MY_NEW_MULTIPLIER to myNewMultiplierResolver`.
3. Inject the new `Factory` into `AdsFormulaComponentRegistry.Factory`.
4. Wire it in `create()` and add a private `createMyNewMultiplierResolverFactory(context)`.

Routers compose over **factories**, so each routing decision runs once per request:

```kotlin
private fun createMyNewMultiplierResolverFactory(
    context: FunctionalStageContext,
): FunctionalStage<AdsFormulaComponentResolverFactory.Input, AdsFormulaComponentResolver> {
    return FeatureToggleFunctionalStageRouter(
        settings = settings,
        setting = ADS_MY_NEW_MULTIPLIER_260916,
        context = context,
        identifierContextKey = AdsFunctionalStageContextKeys.RETAILER_TOKEN_CONTEXT_KEY,
        on = myNewMultiplierFormulaComponentResolverFactory,
        off = noOpFormulaComponentResolverFactory,       // additiveNoOp… for additive components
    )
}
```

Routers available (see `ads-xp-functional-stage` for the full table):
`FeatureToggleFunctionalStageRouter`, the ads experiment routers that `ads-xp-functional-stage`
prescribes (`ViewportExperimentFunctionalStageRouter` by default,
`AdsBackendExperimentFunctionalStageRouter` for speed or latency work only),
`AdsSurfaceFunctionalStageRouter` (surface-scoped — pass the neutral factory as
`defaultFunctionalStage`), `BooleanContextFunctionalStageRouter` (context flags such as
`ModelMultiplierFactory.IS_EU_RETAILER_CONTEXT_KEY`). Nest them when a component needs both a
surface and a gate, as `createIrrelevancePenaltyResolverFactory` does.

The registry is created in both `AdsAuctionRunnerOrchestration` and
`AdsShadowAuctionRunnerOrchestration` through the same `Factory.create(...)`; adding a
component requires no change there unless it needs a new input on
`AdsFormulaComponentResolverFactory.Input` or a new context key.

## Step 6 — Put it in the formula

Auction score (`PCtrPCtoTCpaAuctionScorer.getAuctionScoreFormula`):

```kotlin
variable<Double>(PREDICTED_CLICK_THROUGH_RATE) * variable<Long>(BID) *
    component(AdsFormulaComponentName.PCTR_AUCTION_SCORE_MULTIPLIER) *
    ...
    component(AdsFormulaComponentName.MY_NEW_MULTIPLIER) -
    component(AdsFormulaComponentName.IRRELEVANCE_PENALTY)
```

Bid (`AdsPctoTcpaBidCalculator.getBidFormula`) — same `component(...)` call, on the builder
created from the registry.

**GSP price (`getGspPriceFormula`) — the step that is easy to forget.** The price formula
converts the runner-up's impression-space score back into a click-space price. A multiplier
that is in the auction score but should not change what the winner pays must be divided out:

```kotlin
variable<Double>(RUNNER_UP_AUCTION_SCORE) / expression { ... } /
    component(AdsFormulaComponentName.MY_NEW_MULTIPLIER)
```

Multipliers that _are_ part of the winner's quality term (`pCtr`,
`PCTR_AUCTION_SCORE_MULTIPLIER`) belong in the denominator's
quality expression instead. An additive penalty needs the premium form
`* (1.0 + penalty / runnerUpAuctionScore)` — see the KDoc on `AdsPriceToChargeCalculator`
for why the same runner-up score has to appear in both places.

Bid-side components that scale a logged model output must also be reflected where those
outputs are reported, or bid records will disagree with the auction:
`AdsAdjustedModelScoresCalculator` (pCTR/pCTO/pOV/tCPA) and `AdsAdjustedTasorCalculator`
(tASOR terms) read the multipliers back out of the formulas by component name.

## Step 7 — Read the value back out where needed

Never re-derive a component's value; read the persisted constant:

```kotlin
formula.constants()[AdsFormulaComponentName.MY_NEW_MULTIPLIER.value]?.toDouble() ?: 1.0
```

`AdsAuctionRunnerOrchestration.effectiveAuctionScoreMultiplier` is the existing example.
A formula persisted before the component existed simply has no such constant — always default
to the neutral value.

## Step 8 — Backward compatibility on the evaluation side

A formula is not evaluated where it is built. The auction serializes it into
`AdsImpressionToPriceData` (Dynamo, `ADS_IMPRESSION_TO_PRICE_DYNAMO_TTL_IN_DAYS = 7`) and into
the auction-result event; `AdsPriceToChargeCalculator` evaluates it when the impression is
charged. So the evaluation side must handle **two versions at once**, in both directions:

| Direction             | When it happens                                                                                    | What breaks                                                                             |
| --------------------- | -------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------- |
| Old formula, new code | Up to the 7-day TTL after your deploy, plus every gate rollback and every retailer still gated off | A binding arm you deleted; a constant you assumed is present                            |
| New formula, old code | The deploy window, while old pods still serve pricing                                              | A new `Expression.Variable` nothing binds; a new DSL node type the adapter cannot parse |

### The rules

**1. Emit a named constant, not a new variable.** `Expression.Constant(value, name)` is
self-contained — it evaluates identically on any build because nothing has to bind it. A new
`Expression.Variable` must be bound at evaluation time, and `evaluate()` **throws**
`IllegalStateException("Variable 'x' not found in expression evaluation")` when it is not.
This is why almost every component resolves to a constant. Emit a variable only when the value
genuinely has to be resolved at charge time (as `IRRELEVANCE_PENALTY` does with `RELEVANCE_SCORE`,
still persisted as `"relV1Score"`), and then land the binding arm in its own PR and let it deploy
**before** any writer emits it.

**2. Bind by what the formula asks for, never by what the current scorer emits.** That is the
whole shape of `AdsPriceToChargeCalculator.calculate`:

```kotlin
val variableNames = formula.variables().keys
val variables = buildMap<String, Number> {
    for (name in variableNames) {
        when (name) {
            RUNNER_UP_AUCTION_SCORE -> put(name, runnerUpAuctionScore)
            // Legacy arm: the scorer no longer emits this variable, so only a formula persisted
            // before it stopped doing so still reaches it. Removable once none can remain in Dynamo.
            AUCTION_SCORE_MULTIPLIER -> put(name, auctionScoreMultiplierFor(candidate, formula))
            ...
        }
    }
}
```

Adding a `when` arm is additive and safe. **Deleting one is the breaking change** — it turns
every still-live formula that references that variable into a pricing exception. Keep the arm,
with a comment stating what makes it removable, until no formula referencing it can remain.

**3. Read new constants with a neutral default.** `constants()[NAME.value]?.toDouble() ?: 1.0`
(or `?: 0.0`). An older formula simply has no entry, and the neutral default makes it collapse
to its original behavior. Never `requireNotNull` a component constant.

**4. A name change is the only versioning mechanism you have.** A persisted formula carries a
name and a number and nothing else — the reader cannot tell which build wrote it. So if a
component's _meaning_ changes (a scale factor becomes a delta, a multiplier moves from the score
to the bid, the units change), you must introduce a **new** `AdsFormulaComponentName` value and
leave the old one readable. Changing what an existing name means silently re-prices every
formula already in Dynamo.

**5. Migrating a value off a persisted field — decide authority per formula.** When a component
takes over a value that used to travel as its own field (`auctionScoreMultiplier`,
`crossRegionMultiplier`), the reader must pick exactly one source
_per formula_, or it double-applies. The existing pattern:

```kotlin
private fun auctionScoreMultiplierFor(candidate: AdsSlottedCandidate, formula: Expression): Double {
    val component = formula.constants()[PCTR_AUCTION_SCORE_MULTIPLIER.value]?.toDouble() ?: NEUTRAL_MULTIPLIER
    // The formula carries it → bind neutral and let the constant apply it once.
    // The component is neutral or absent (an older formula) → bind the recorded field.
    return if (component == NEUTRAL_MULTIPLIER) candidate.auctionScoreMultiplier else NEUTRAL_MULTIPLIER
}
```

Keep the persisted field with a neutral default so historical rows and events still deserialize
— `AdsImpressionToPriceData.crossRegionMultiplier` and `.relevanceScore`
both do this, each with a KDoc saying why the field survives the migration.

**6. A gated-off component still changes the formula's shape.** With the gate off you persist
the neutral constant, not the pre-component tree (see `neutralIrrelevanceGspFormula`, where the
premium term stays in the tree with a `0.0` numerator). That shape must price identically to
the pre-component formula — assert it, don't assume it.

**7. New DSL node types are a two-phase rollout.** `ExpressionGsonAdapter.deserialize` throws
`IllegalArgumentException("Unknown Expression type: …")` on a node it does not know. Build
components from the existing nodes — `Constant`, `Variable`, `Multiply`, `Divide`, `Add`,
`Subtract`, `Max`, `Min`, `CoerceIn`. If one genuinely needs a new node, land and fully deploy
the adapter's read support before any writer emits it, exactly like adding a proto field.

### Rollout ordering

1. **PR 1 — reader first.** Teach the evaluation side both shapes: the binding arm, the
   neutral-default constant read, the fixtures and tests. Ship and deploy it.
2. **PR 2 — writer.** Start emitting the component behind its gate; ramp the gate.
3. **Cleanup — last.** A legacy binding arm or persisted field may only be removed once no
   formula referencing it can still be in Dynamo: at least the 7-day TTL after the last write
   that could have produced it. A gate rollback restarts that clock.

### What to test

Put each persisted shape in `GspPriceFormulaFixtures` (testFixtures) rather than rebuilding it
inline, then cover all four cases in `AdsPriceToChargeCalculatorTest`:

- the **new** shape prices as intended;
- a formula **built before your component** prices exactly as it did before — the existing
  `given a formula built before the pctr component when evaluating then binds the candidate multiplier`
  test is the template;
- the **gated-off / neutral** shape prices identically to the pre-component formula;
- the formula **round-trips through `ExpressionGsonAdapter`** and prices the same after
  deserialization (`ExpressionGsonAdapterTest` covers the DSL side).

If your component migrates a value off a persisted field, also assert the no-double-apply case
in both states: component present and non-neutral (field ignored) and component absent (field
honored).

## Step 9 — Tests

Unit tests only; no integration test is needed for a component. The first three live under
`ads-server/ads-serving/src/test/kotlin/com/faire/ads_server/auctions/`, the fourth under
`.../ads_server/pricing/`.

1. **`Ads<Feature>FormulaComponentResolverTest`** (`formula_components/`) — construct the real
   `Factory` with `FakeSettings.create(definitions = setOf(AdsAuctionSetting))`, build
   candidates with `AdsAuctionCandidateDataFactory.build(...)`, and assert on the exact
   expression: `assertThat(resolver.process(input)).isEqualTo(Expression.Constant(0.5, name = "myNewMultiplier"))`.
   Cover applicable, non-applicable, and missing/unknown-input cases.
2. **`AdsFormulaComponentRegistryTest`** — add cases proving the routing: gate on registers your
   resolver, gate off (and any excluded surface) registers the no-op, and resolving through the
   registry produces the multiplier vs the neutral constant.
3. **`PCtrPCtoTCpaAuctionScorerTest` / `AdsPctoTcpaBidCalculatorTest`** — prove the component is
   in the formula and, for auction-score multipliers, that the GSP price is unchanged when the
   multiplier is applied (the divide-out invariant). Compare against an `expression { ... }`
   built with the DSL, and `evaluate` both formulas.
4. **`AdsPriceToChargeCalculatorTest`** — the compatibility cases from Step 8: new shape,
   pre-component shape, gated-off neutral shape, Gson round-trip, and no-double-apply if you
   migrated a value off a persisted field. Shapes go in `GspPriceFormulaFixtures`.

Follow `kotlin-testing` conventions: flat classes, backtick `given … when … then …` names,
AssertJ, no `@Nested`.

Test sources are globbed, so a new test file needs no `srcs` change — only add to `deps` in the
package's `BUILD.bazel` if you introduce a new module dependency.

## Step 10 — Validate

```bash
bazel test //ads-server/ads-serving/src/test/kotlin/com/faire/ads_server/auctions/formula_components:formula_components_unit_test --config=remote_cache
bazel test //ads-server/ads-serving/src/test/kotlin/com/faire/ads_server/auctions/scoring:scoring_unit_test --config=remote_cache
bazel test //ads-server/ads-serving/src/test/kotlin/com/faire/ads_server/auctions/bidding:bidding_unit_test --config=remote_cache
bazel test //ads-server/ads-serving/src/test/kotlin/com/faire/ads_server/auctions:auctions_unit_test --config=remote_cache
bazel test //ads-server/ads-serving/src/test/kotlin/com/faire/ads_server/pricing:pricing_unit_test --config=remote_cache
```

Use `--config=faire_remote_executor` on cloud agents; see `run-bazel`.

## Pre-merge checklist

- [ ] Enum entry added with a camelCase `value`; no existing value renamed or reused.
- [ ] Resolver is `internal`, with a `@Singleton` `Factory` implementing `AdsFormulaComponentResolverFactory`.
- [ ] Settings, caches, and batch reads happen in the factory — `process()` does no I/O.
- [ ] Constant is named `input.name.value`.
- [ ] Gating lives in `AdsFormulaComponentRegistry.Factory`, not in the resolver.
- [ ] `off` / default branch is the correct neutral resolver (`1.0` multiplicative, `0.0` additive).
- [ ] Component divided out of `getGspPriceFormula` (or deliberately priced in, stated in the KDoc).
- [ ] `AdsAdjustedModelScoresCalculator` / `AdsAdjustedTasorCalculator` updated if the component scales a logged model output or tASOR.
- [ ] Any consumer reading the value back does so via `formula.constants()[name.value]` with a neutral default.
- [ ] Component resolves to a named constant; if it emits a new `Expression.Variable`, the binding arm shipped in an earlier, already-deployed PR.
- [ ] No existing `when` arm in `AdsPriceToChargeCalculator` deleted, and no persisted field removed, while a formula referencing it can still be within the 7-day Dynamo TTL.
- [ ] Changed meaning → new `AdsFormulaComponentName` value, not a redefinition of an existing one.
- [ ] Only existing `Expression` node types used (no adapter change).
- [ ] Resolver test, registry routing test, formula placement test, and the Step 8 compatibility tests added.
- [ ] Rollout gate defaults to off in production with a dated name and `notifyAfter`.
