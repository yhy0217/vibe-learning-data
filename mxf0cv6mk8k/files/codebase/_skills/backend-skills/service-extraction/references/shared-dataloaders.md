# Shared Calculator DataLoaders

Faire shares calculators between the monolith and extracted services by putting the calculator in
`:core` and giving it a nested `interface DataLoader` that each runtime implements over its own
data. Dozens of calculators follow this shape, and every one of them is a place where two
implementations can quietly disagree.

The seam only works if the two implementations are **interchangeable**. In practice they usually
are not, because the interface asks the loader for an answer rather than for data, so each
implementation ends up owning a copy of the resolution logic — written by whoever read the other
side's class and transcribed it.

## The one rule

> A `*.DataLoader` returns **facts**, never **decisions**.

If two implementations of the same loader can return different values for the same logical input,
the interface is wrong, not the implementation.

## Pick the shape first

Three shapes exist in this family and they need different treatment. Most seams are A or B.

| Shape                                    | Seam                                                                  | Right form                                                                                                                                 |
| ---------------------------------------- | --------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------ |
| **A** — batch fetch, no decision         | a collection of keys in, a `Map` out                                  | plain interface. Nothing to extract; the rules below apply as hygiene only — no stubs, declared partial-result semantics, no `ReadSession` |
| **B** — fetch a set, then decide over it | one query, then a filter or a selection over the rows it returned     | loader returns the set, a pure `object` in `:core` filters or selects. **This is the default.**                                            |
| **C** — precedence across costly sources | several candidate sources, short-circuiting before the expensive ones | abstract class, final chain method, one abstract hook per costly source. **Not for shape B.** [Details](#precedence-across-costly-sources) |

Most divergences are **B**, where the data is already in hand and the fix is a pure function. Reach
for C only when skipping a step avoids a real round trip — it re-couples fetching and deciding in one
class, which is the coupling everything else here exists to break.

## Three tiers

| Tier               | Where                                                 | What it holds                                                                                                        | Deps allowed                                                          |
| ------------------ | ----------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------- |
| 1. Fact type       | `:core:core-X-api`                                    | data classes / `sealed interface` describing _candidates and inputs_                                                 | none — no `ReadSession`, no `Db*` entity, no Guice                    |
| 2. Pure resolver   | `:core:core-X`                                        | `object` (or pure class): precedence, defaulting, tie-breaks, expiry/active-window filtering, eligibility predicates | none                                                                  |
| 3. DataLoader impl | the service module (`backend/*`, `carts/`, `crm/`, …) | fetching only                                                                                                        | `*Queries`, `Transactor`, RPC clients, caches, projection→DTO mapping |

What the three tiers look like written out. The fact type carries candidates, never a verdict:

```kotlin
// tier 1 — :core:core-X-api
data class RewardCandidates(
    val activeRewards: List<Reward>,
    val accountTier: AccountTier,
    val enhancedPricingEnabled: Boolean,
)

data class Reward(val code: String, val amountMinor: Long, val expiresAt: Instant?)
```

The resolver is an `object` with no injected dependencies, so its test needs no mocks:

```kotlin
// tier 2 — :core:core-X
internal object RewardResolver {
    fun select(candidates: RewardCandidates, now: Instant): Reward? {
        return candidates.activeRewards
            .filter { it.expiresAt == null || it.expiresAt > now }
            .maxByOrNull { it.amountMinor }   // stated tie-break, identical on both sides
    }
}
```

The loader fetches and maps, and that is all it does:

```kotlin
// tier 3 — the service module
internal class ServiceRewardDataLoader @Inject constructor(
    private val rewardQueries: RewardQueries,
) : RewardCalculator.DataLoader {
    override fun loadRewardCandidates(accountToken: Token<ACCOUNT>): RewardCandidates = ...
}
```

Service-specific adapters — converting a Hibernate entity or a proto into the tier-1 type — belong
**outside** the `-api` module, as extension functions in the service that owns the source type.
Otherwise `-api` grows a dependency on one runtime's entities and stops being shareable.

## Tier 3: what a DataLoader may not do

Each of these is a _decision_, so each belongs in tier 2:

1. **A precedence chain** — any `?:` or `when` that selects between **different sources**.
   Defaulting a single fetch's null (`findByTokenOrNull(...) ?: throw notFound()`) is fine;
   `storeDefault ?: lastOrder ?: storefront` is not.
2. **A flag or experiment read** — `settings.getAndRecordAssignment(...)`, `settings.get(...)`.
   The flag _value_ is an input to the decision, so it belongs in the parameters. Read inside the
   loader, nothing stops the two runtimes reading different settings, keying on different subjects,
   or recording a different number of exposures — and the decision can no longer be tested as a pure
   function of the flag. Check the setting's declared `identifierType` before assuming what the
   subject is; a flag about a user-facing experience is often still keyed on the account rather than
   on the acting user, and guessing wrong silently re-buckets every exposure.
3. **Ambient session reads** (`sessionDataProvider.get()`, `ActionScoped<…>.get()`) used to derive
   a subject — user token, locale, currency — that the interface should have taken as a parameter.
4. **A business predicate re-expressed as SQL / Yawn criteria** when a shared generator or
   resolver already owns it. Moving `freeShippingUntil > now AND (expiresAt IS NULL OR …)` into a
   criteria means the rule now has two homes.
5. **Active-window, expiry, or eligibility filtering** that the `Real*` service could do once for
   both runtimes.
6. **`TODO()`, `NotImplementedError`, or `serverError()` in a bound implementation.** If a service
   does not need a method, the interface is too wide — split it.
7. **`ReadSession` or a Hibernate entity in the shared interface signature.** An extracted service
   cannot supply either, so the seam is not really a seam.
8. **An unspecified selection rule.** If a method returns one row out of a set, the ordering and
   tie-break _are_ the contract. `firstOrNull` over a query with no `ORDER BY` is not a selection
   rule, it is an accident of the query plan — and it will not match the other side's `maxBy`.
   See the worked example below.

## Read the collaborator, not the loader

The rules above catch decisions written **in** the loader. The costliest divergences are not there.

A loader that delegates — to a `*Manager`, a `wireCache`, a shared `*Queries` — inherits everything
that collaborator does: its state filter, its ordering, its expiry handling, its null-gating, and
its caching. Two loaders can look equivalent side by side and still return different rows, because
the difference is one level down.

So: **diff the collaborators, not the two loader bodies.** For each side, answer in writing —

- What does the underlying query filter on, and what does it deliberately _not_ filter on?
- Is there an `ORDER BY`? If not, the result order is a query-plan property, not a contract.
- Is anything cached, at what scope, and what invalidates it? An action-scoped cache that some
  write paths bypass will serve a stale snapshot on one side and not the other.
- Does the mapping to the shared type gate any field on something the other side cannot see?

**Worked example.** Two implementations of a loader that returns the retailer's active reward. Read
side by side they are a few lines each and look like a clean pair:

```kotlin
// monolith
override fun loadReward(token: Token<ACCOUNT>): Reward? {
    return rewardManager.getActiveRewards(token).firstOrNull { it.code in REWARD_CODES }
}

// extracted service
override fun loadReward(token: Token<ACCOUNT>): Reward? {
    return rewardQueries.findActiveByCode(token, REWARD_CODES).maxByOrNull { it.expiresAt }
}
```

Neither body contains a precedence chain, a flag read, or anything else the rules above flag. They
still disagree four ways, and all four live one level down:

|         | Monolith                                                    | Extracted service                               |
| ------- | ----------------------------------------------------------- | ----------------------------------------------- |
| Fetch   | `getActiveRewards` — every active reward, **no `ORDER BY`** | code filter pushed into SQL                     |
| Select  | `firstOrNull` — whichever row the query plan yields first   | `maxByOrNull { expiresAt }`                     |
| Cache   | `getActiveRewards` caches per account per action            | none                                            |
| Mapping | amount null-gated on a column the replica does not carry    | read directly, so the gate cannot be reproduced |

**Selection** agrees only while at most one reward matches; a second one is reachable through any
regrant path. **Caching**: the write paths that mutate the entity directly bypass the manager and so
never invalidate its cache, meaning one side can serve a stale snapshot within a request while the
other cannot. **Mapping**: when the replica lacks the column the gate reads, the divergence is
deterministic and needs no second row at all.

None of this is visible in the loaders. Tracing the collaborator is the only thing that finds it.

## Interface design rules

- **If a method must return one value chosen from several sources, the method is mis-shaped.**
  Either return the candidates (tier 1) and let the shared caller resolve, or have the caller pass
  the already-resolved value in. A return type carrying a single pre-resolved field (`bestAddress`,
  `defaultX`, `effectiveY`) is the tell.
- **Declare read consistency per method** in the KDoc — replica vs primary, and why. A method that
  exists to observe an asynchronously-written column must say "primary"; a replica read silently
  defeats it.
- **Declare partial-result semantics** for batch methods — does a missing key throw, or is it
  omitted from the returned map? `getValue` and a cache returning a partial map are not the same
  contract.
- **No defaulted methods with bodies** in a shared DataLoader interface — that is logic in the seam.
- Keep the interface **use-case shaped and batched**, not one method per fetch, so a remote
  implementation needs one round trip rather than N.
- **Do not flatten a short-circuiting chain into an eagerly-populated record.** If the precedence
  stops at the first hit, a record of resolved candidates runs every fetch on every call. Price each
  step before you flatten — an extra cross-service RPC on the common path is a worse regression than
  the drift you set out to fix. See [Precedence across costly sources](#precedence-across-costly-sources).

## Parity is enforced by tests, not by review

Today a diverging pair is green on both sides: the service-side loader has a test that pins the
service's behavior, and the monolith loader usually has no test at all.

- Write the **pure resolver's** unit test once, in `:core`, with no mocks. If a resolver test needs
  `mockk` or a mocked `ReadSession`, data access leaked into tier 2.
- For every shared DataLoader with two bound implementations, add an **abstract contract test** in
  the shared module that both implementations' test classes extend, covering every branch of the
  fact-gathering contract (missing row, empty input, batch with a hole, read-consistency
  expectation).
- Load `kotlin-testing` before choosing a source set. Contract tests over replicated tables are
  usually component tests; do not copy the level from a neighbouring file.
- For behavior that a contract test cannot reach, reuse the shadow-read comparison harness that
  already exists on whichever side you are changing rather than adding a second one. These harnesses
  run the shadow **off-thread, after the enclosing transaction closes**, so anything session-bound —
  a lazy Hibernate association, an action-scoped value — must be snapshotted into a plain value
  before it is handed to the comparator. Reading it inside the shadow throws, or worse, silently
  reports a difference that does not exist.

## Worked example — the pre-resolved field

The single most productive tell is a return type carrying one already-resolved field:

```kotlin
data class CalculatorAccount(
    val token: Token<ACCOUNT>,
    val bestAddress: Address,   // <- resolved by whom, from what?
)
```

`bestAddress` is not a fact. Producing it means choosing between an explicitly-passed address, an
address on the acting user, a stored default, the address on the last completed order, and a
country-only floor. The interface asks each implementation for the winner, so each implementation
writes its own chain — and they are written by different people at different times, each reading
whichever existing chain they happened to find.

The failure mode this produces is not a clean two-way split. It is a family of near-identical chains:
one consults the acting user only behind a flag, one skips the last-order step entirely, one falls
back to a country-only address where the others fall back to a real one, one splices in a helper
whose KDoc says it is for fuzzy geo lookups and explicitly not for shipping or billing.

That last one is worth dwelling on, because it shows why these survive review. A geo helper that
returns the storefront address **only when it has a postal code**, then falls back to the stored
default, agrees with a proper ship-to chain on a large fraction of real accounts and diverges on the
rest. The divergence is data-dependent, so it is invisible in any test that does not deliberately
construct the postal-code case, and the two chains look equally reasonable in a diff.

The fix is the one rule: return the candidates, resolve once. Where the candidates are all cheap,
that is shape B — a fact type and a pure resolver. Where some of them cost a round trip, it is shape
C, below.

## Precedence across costly sources

Shape B flattens cleanly: one query, all the data in hand, a pure function decides. Shape C does not.
A precedence chain **short-circuits** — when an early candidate hits, the later fetches never run,
and one of those may be a cross-service RPC. Flattening that into an eagerly-populated candidates
record runs every fetch on every call and discards most of them. That is a worse regression than the
drift you set out to fix.

So the chain has to keep the fetches behind it. Put the precedence in a **final method on an abstract
class**, with the costly steps as abstract hooks each service implements:

```kotlin
// :core:core-X-api
abstract class DestinationPrecedence {
    // final by default in Kotlin — a subclass cannot replace the chain
    fun resolve(ctx: DestinationContext): Destination {
        ctx.explicitDestination?.eligible()?.let { return it }
        if (ctx.enhancedUxEnabled && ctx.actingUserToken != null) {
            getUserActiveDestination(ctx.actingUserToken)?.eligible()?.let { return it }
        }
        ctx.storedDefault?.eligible()?.let { return it }
        getLastOrderDestination(ctx.accountToken)?.eligible()?.let { return it }
        return countryFloor(ctx.country)
    }

    protected abstract fun getUserActiveDestination(userToken: Token<USER>): Destination?
    protected abstract fun getLastOrderDestination(accountToken: Token<ACCOUNT>): Destination?
}
```

Candidates the caller already holds ride in on the context by value; only the ones that cost a round
trip are hooks. Same laziness as a hand-written chain, but there is only one chain.

**It must be an abstract class, not an interface with a default method.** A Kotlin interface method
with a body is implicitly `open` and cannot be made final, so nothing stops one runtime overriding
the shared chain with its own — and once it does, the shared chain is dead code on that side while
still looking authoritative to the next reader. A member of an abstract class is final unless marked
`open`, so the compiler enforces what review misses. This is not hypothetical: it is exactly how a
shared default chain and its monolith override end up with different eligibility checks.

Testing stays mock-free: subclass with hooks returning fixtures, and assert the hooks that should not
fire were not called. That assertion is the only thing keeping the laziness from silently regressing.

## Never inherit a classification you did not make

An audit that classified a set of loader pairs as "clean" is evidence about the method used, not
about the pairs. If the classification came from reading the two loader bodies side by side, it
cannot have caught a collaborator divergence — by construction, since those are invisible there.

Treat any such list as a queue of untraced work items, not as clearance. Before copying from a pair
someone else called clean, answer the four collaborator questions yourself, for both sides, in the
PR description.

## Checklist before opening the PR

- [ ] You answered the four collaborator questions from
      [Read the collaborator, not the loader](#read-the-collaborator-not-the-loader) — query
      filters, `ORDER BY` presence, cache scope and invalidation, field-mapping gates — for **both**
      sides, in the PR description. Reading the two loader bodies is not enough.
- [ ] If the method returns one row from a set, the ordering and tie-break are stated in the
      interface KDoc and identical on both sides.
- [ ] Read consistency and partial-result semantics match the interface KDoc; if the KDoc does not
      state them, add them in the same PR.
- [ ] Any precedence, expiry, or eligibility rule you were about to write already exists in a
      `:core` resolver, or you added one and unit-tested it there with no mocks.
- [ ] A contract test covers both implementations, not just the one you wrote.
- [ ] You did **not** transcribe the other runtime's implementation. If you found yourself reading
      it to copy behavior, that behavior belongs in tier 2.

## Related Playbooks and Skills

- [guardrails playbook](guardrails.md) — cross-cutting rules for every extraction PR, including where to
  install service-specific bindings.
- [replicated-view playbook](replicated-view.md), [migrating-entity playbook](migrating-entity.md) — sourcing the data a
  tier-3 loader fetches.
- `kotlin-testing` — choosing unit vs component vs integration for the resolver and contract tests.
- `styleguide/modularization-conventions.md` — which module tiers 1 and 2 belong in.
