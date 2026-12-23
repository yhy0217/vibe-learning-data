---
name: add-taktile-limit-increase-field
description: Add a field to the Taktile limit-increase flow payload (LimitIncreaseTaktileFlowRequest) when the value already exists — on the wire, loaded by a producer, or in our own database and reachable without a new module dependency — including declaring it on a shared IDV type when that is its natural home. Classifies the field, makes the Kotlin change, updates the wire-contract tests, and produces the field contract for the Taktile schema owners. Only run this when a human explicitly asks for it by name — do not self-trigger from a description match. If the value does not exist yet, this skill stops and points at request-taktile-limit-increase-field.
disable-model-invocation: true
metadata:
  id: 9b484f88-a34f-413b-aa57-d360ee9f602c
  version: 4
  product_area: NET_TERMS
---

# Add a field to the Taktile limit-increase payload

`LimitIncreaseTaktileFlowRequest` is the shared input payload for all three Taktile limit-increase
flows. This skill adds a field to it when the value **already exists** — either already on the wire,
already loaded by a producer, or stored in our own database and reachable without a new module
dependency (tier 5).

If the value does not exist yet — it needs an external call, a model nobody scores, or something we
do not persist — this is the wrong skill. Use `request-taktile-limit-increase-field` instead.

## Constraints

MUST NOT invent an **ML model name** (e.g. `xgb_na_bm_signup_pd_202501`). Copy it verbatim from the
caller. It is the JSON wire key, so a typo silently yields `null` forever instead of erroring.

MUST NOT invent a **Kotlin property name or type**. Copy those from the existing Kotlin declaration.
A wrong type breaks the Taktile flow in production. Tiers 4 and 5 introduce a property that does not
exist yet, so there is no declaration to copy the _name_ from — ask the caller for it. The type and
nullability still come from a declaration: the source expression's.

If either is missing, ask before proceeding — do not guess or invent a value.

MUST NOT generate Taktile schema JSON. The schema is not in this repo and cannot be read from here
(see "Why no schema" below). Emit the field contract and let the schema owner apply it.

MUST NOT proceed past Step 1 if the field does not classify into a tier. Stop and hand off.

MUST NOT add a new top-level property to `LimitIncreaseTaktileFlowRequest` for a retailer-, store-,
business-identifier- or network-level attribute **that is already reachable from an entity the shared
type's producer loads**. Its home is the matching shared IDV type — that is tier 4. Do not invent a
limit-increase-only slot to dodge tier 4's sign-off requirement. This does not apply to tier 5: a
value needing a query the shared producer does not make belongs on `LimitIncreaseTaktileFlowRequest`,
so the other three flows do not pay for it.

## Step 1 — Classify the field (do this before anything else)

The payload mixes two slot styles, and which slot the value belongs to decides the entire change.

| Where the value lives                                                                                                                                                                                                     | Tier | Repo change                                                                                                                              |
| ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---- | ---------------------------------------------------------------------------------------------------------------------------------------- |
| Already inside `retailerData`, `storesData`, `businessIdentifierData`, or `networkInformationData`                                                                                                                        | 1    | **none** — these are shared IDV types serialized whole, so the field is already on the wire                                              |
| Already inside a Creditsafe / Experian report under `externalConnectionsData`                                                                                                                                             | 1    | **none** — those are whole `Map<String, Any?>` blobs                                                                                     |
| A comparison, threshold, bucket or boolean **derived from** a value already on the wire                                                                                                                                   | 1    | **none** — ship the value, put the derivation in the Taktile rule                                                                        |
| A retailer-, store-, business-identifier- or network-level attribute that **belongs** in one of those four objects but is not declared on the type yet, and is reachable from an entity the type's producer already loads | 4    | one line on the shared type + one line per producer that constructs it; changes 4 Taktile payloads, so needs schema-owner sign-off first |
| On `VerificationsVendorUserData` but dropped by `toLimitIncreaseUserData()`                                                                                                                                               | 2    | two lines                                                                                                                                |
| A sign-up model score the rule pipeline already emits                                                                                                                                                                     | 3    | const + field; one line for B&M, nine edits for NBM                                                                                      |
| A value stored in **our own database**, reachable with **no new module dependency**, via a query the flow does not yet make                                                                                               | 5    | new or extended producer in `backend-net-terms` + a slot on the request; cost check required                                             |
| Anything else — an external call, or a computation that does not already happen                                                                                                                                           | STOP | **STOP**                                                                                                                                 |

"Anything else" includes: an external or vendor call, a model the pipeline does not already score, or
no existing accessor at trigger time. It does **not** include a field that merely has no Kotlin
declaration yet — if the value is already loaded by the shared type's producer and only needs
declaring, that is tier 4. Nor does it include a database read the flow does not yet make — that is
tier 5.

**Read "does not already happen" literally — it separates tier 3 from STOP.** Tier 3 re-runs the
sign-up pipeline, which does call SageMaker and does recompute; that is not a STOP, because the run
already happens and you are only asking for one more output from it. The test is whether the existing
pipeline already emits this model — if the model would have to be added to it, that is a STOP however
reachable it looks. "Not persisted anywhere" is not itself a STOP either: sign-up features are stored
nowhere and are still tier 3. What decides the tier is whether something already reaches the value.

**Tier 1 vs tier 4 is the distinction people get wrong.** Tier 1 is "the field is already declared on
the shared type, so it is already on the wire — do nothing." Tier 4 is "the field is not declared
yet, but it belongs on that type and the producer already has the data." Both concern the same four
slots. Ask the value's natural home first: a retailer attribute belongs in `retailerData`, and the
fact that `retailerData` currently lacks the property is not a reason to put it somewhere else.

When you hit STOP: do not change anything. Explain which check failed, then offer to run
`request-taktile-limit-increase-field`. Do not switch to it silently — the classification can be
wrong, and turning "make this change" into "file a request" without asking is surprising. If the
caller declines, say there is nothing further this skill can do and stop. Do not re-classify to find
a tier that fits, and do not make a partial change.

## Step 2 — Required inputs

Do not ask for the ML model name or the Kotlin property name before this step — neither is knowable
until the tier is settled. Then ask for anything missing, and do not guess:

- the field, and which tier it classified into
- for tier 3: the **exact versioned model name**, e.g. `xgb_na_bm_signup_pd_202501`. This string is
  the JSON key on the wire, so a wrong value silently produces `null` forever rather than an error
- the Kotlin property name to use — tiers 2–5 only, there is no new property for tier 1
- for tier 4: the **source expression** on the already-loaded entity, e.g. `dbRetailer.paymentTerm`.
  Take nullability from the **Kotlin declaration, never the JPA annotation** — the two are
  independent. `DbRetailer.maximumAvailablePaymentTerm` is a plain `@Column` yet a non-null
  `PaymentTerm`. A non-null type forces every construction site to supply the value rather than
  silently defaulting
- **whether the field is sensitive.** Every tier ships the value to a third-party vendor; tier 4 ships
  it in four payloads. Personal or partial payment data, and anything a team withheld on purpose,
  needs that team's agreement separately from schema-owner sign-off. `ownerData`'s
  `defaultPaymentInstrumentData` is dropped deliberately — establish why before un-dropping it
- who owns the Taktile schema (ask the caller; do not assume). **For tier 4 this is four owners, not
  one** — see the blast-radius list in tier 4. Ask for all of them, and say plainly that the change
  cannot merge before they have signed off

## Step 3 — Closed change list

Make exactly the edits for the classified tier. Make no other change.

Sections are ordered by payload slot, matching the Step 1 table, so tier 4 follows tier 1.

### Tier 1 — no repo change

The field is already being serialized. Skip to Step 5.

### Tier 4 — declare a new field on a shared IDV type

The four shared types all live in one file:
`backend/backend-risk/backend-risk-api/src/main/kotlin/com/faire/idv/verifications_vendor/RetailerPostOrderVerificationsFlowRequest.kt`
(`VerificationsVendorRetailerData`, `VerificationsVendorRetailerStoreData`,
`VerificationsVendorBusinessIdentifierData`, `VerificationsVendorNetworkInformationData`).

**Do not route around this tier.** The tempting alternative — a limit-increase-scoped producer plus a
new top-level property on `LimitIncreaseTaktileFlowRequest` — was tried for `paymentTerm` and
reverted. It opens a second DB read for a column the shared producer already had in memory, puts a
retailer attribute outside `retailer_data` where no consumer will look for it, and needs a producer,
a request field and a `@Dependency` on both graphs — where tier 4 needs none of that, since
`retailerData` is serialized whole. If you catch yourself adding a top-level slot for a
retailer/store/identifier/network attribute, the answer is tier 4, or a STOP if sign-off cannot be
obtained.

**Confirm reachability before editing.** The tier holds only if the type's producer already loads the
source entity. Both producers of `VerificationsVendorRetailerData` call
`RetailerQueries.findByToken(session, retailerToken)`, so any `DbRetailer` column is one line and no
new query. If the value needs an entity or call the producer does not already make, go back to Step 1
and STOP.

**It also assumes a trusted, internally supplied token.** `findByToken` is a global lookup with no
ownership check; these producers are safe today only because the token arrives in a job payload from
internal callers (`RealLimitsCalculator`, `RealOnboardingSignupCreditService`,
`NonBMNAMRetailerInitialLimitJobHandler`), not from a request. Confirm that still holds. If a
caller-supplied token can reach the producer, the field must load through a session-derived owner —
and that is no longer tier 4.

1. **The type.** Add the property next to the semantically related existing field (`paymentTerm` went
   beside `termsLimitCents`), matching the source's nullability.

2. **Every producer that constructs the type.** Enumerate them first rather than discovering them
   through compile errors:

   ```bash
   grep -rn "VerificationsVendor<Type>(" --include='*.kt' .
   ```

   For `VerificationsVendorRetailerData` there are two, both in `backend/backend-vendor-data-producer`:
   `VerificationsVendorRetailerDataProducer.kt` and
   `VerificationsVendorFairePayApplicationRetailerDataProducer.kt`.

   **The FairePay producer deliberately hardcodes some fields** (`isUpmarket = false`,
   `isConnectedToBlockedRetailer = false`, commented "not used for Faire Pay KYB/KYC"). Decide whether
   the new field is meaningful there or should be a deliberate constant — do not blindly copy either
   the real expression or the hardcode — and state the decision to the caller, since it is a judgement
   about another team's payload. `paymentTerm` passes the real value in both producers because a
   retailer's term is relevant to a KYB/KYC review; read that as a decision, not a default.

**Blast radius — state this to the caller before editing, not after.** The type is serialized whole
into four Taktile request shapes, so the new key appears in all four payloads:

| Request shape                               | Module              | Owner to notify           |
| ------------------------------------------- | ------------------- | ------------------------- |
| `LimitIncreaseTaktileFlowRequest`           | `backend-net-terms` | the limit-increase caller |
| `RetailerPostOrderVerificationsFlowRequest` | `backend-risk`      | post-order IDV            |
| `FairePayApplicationVerificationRequest`    | `backend-payments`  | Faire Pay                 |
| `CreditSafeTaktileRequest`                  | `backend-net-terms` | Creditsafe net terms      |

Any of those schemas that sets `additionalProperties: false` **starts rejecting requests on deploy**
until it is updated. So the schema updates land first: this is the same provider-before-consumer
ordering `AGENTS.md` requires for cross-service contracts. Say so, and keep the PR in draft until the
owners confirm.

### Tier 5 — a database value the flow does not yet read

Admission test. **Both parts must hold**, and both are mechanically checkable — do not substitute a
judgement about whether the query "feels cheap":

1. **No new module dependency.** The calling module's `BUILD.bazel` already declares whatever provides
   the accessor. `backend-net-terms` already depends on `backend-orders-api`, so
   `CalculatedBrandOrderService` is reachable from there with no build change. If you would have to add
   a dependency, that is a STOP, not a tier 5.
2. **The value lives in our own database.** A read against our schema. An external or vendor call is
   never tier 5 even when its client is already on the classpath, and neither is a model score — that
   is tier 3 or a STOP.

**Cost check — required, because both parts pass for unbounded queries.** "In our database" does not
mean cheap: an aggregate over a retailer's orders scales with their history. Establish whether the
read is a bounded lookup or a scan/aggregate, tell the caller which, and put it in the PR description.
Never add a query whose cost is unbounded and unstated.

**Where the producer goes.** The graph runs producers **in parallel**, and five already open their own
short `transactor.callReplicaReadOnly`. Placement follows from that:

- **Reachable from an entity a producer already loads → extend that producer.** No new query at all.
  `dbRetailer.paymentTerm` is the model: `VerificationsVendorRetailerDataProducer` already had the
  entity in scope, so the field cost one line.
- **Needs a different query → give it its own producer.** It then runs concurrently with the others
  instead of lengthening an existing one.
- **Never re-load an entity another producer already holds** to read one more field off it. That is a
  duplicate query for no gain.

Do **not** consolidate the graph's database reads into a single producer. It serialises reads that
run in parallel today, and builds one large producer against the `producers` skill's "keep producer
scope small and focused".

**Name and shape of the new producer.** Every producer in this graph returns a named data class (or a
`List` of one) and is named after it, scope-prefixed — `LimitIncreaseExternalConnectionsDataProducer`
returns `ExternalConnectionsData`. Follow both halves:

- **Return a named type, never a bare scalar.** Two producers returning `Long` collide and then need a
  `@Qualifier` to tell apart. Tier 5 accumulates fields, so bare scalars generate collisions.
- **Name the class after what it returns**, prefixed by scope: `LimitIncrease<Thing>DataProducer`.

**Which slot.** Tier 5 work is limit-increase-specific, so the value goes on
`LimitIncreaseTaktileFlowRequest`, not a shared IDV type: `backend-vendor-data-producer` cannot reach
net-terms or orders services anyway, and the other three flows should not pay for a query they did not
ask for. This is the one case where a new top-level slot is correct.

**Parameters that change the meaning are required caller inputs.**
`totalOutstanding(session, dbRetailer, excludedTerms)` is undefined without `excludedTerms` —
net-terms-only and everything-included are different numbers. Ask, and never infer, exactly as with an
ML model name.

### Tier 2 — surface a dropped owner field

Both edits are in
`backend/backend-net-terms/src/main/kotlin/com/faire/net_terms/limit_increase/LimitIncreaseTaktileFlowRequest.kt`:

1. Add the property to `LimitIncreaseTaktileFlowRequest.UserData`.
2. Map it in `toLimitIncreaseUserData()`, the projection that deliberately drops payment-instrument
   and checkout fields.

### Tier 3 — add a sign-up model score

The two flows reach the score by different routes, so this is the only tier where B&M and NBM
diverge. One pipeline invocation scores every model in the sign-up queue — `modelNames` filters the
_results_, not the work — so asking for one more score costs nothing at runtime.

1. **Both flows.** In `LimitIncreaseTaktileFlowRequest.kt`: add an `internal const val <NAME>` to the
   companion holding the exact model name, and a `Double?` property on `InternalModelData` annotated
   `@SerializedName(<NAME>)`. One constant serves both the model lookup and the wire key, so the name
   queried and the name on the wire cannot drift.

2. **B&M.** In `LimitIncreaseInternalModelDataProducer.kt`: add the constant to the `setOf(...)`
   passed to `fetchScores`, and read the value out of the returned map. This is the whole B&M change.

3. **NBM.** The evaluator already fetches its models in one batch, but the value is then
   hand-threaded into the request graph, so it takes nine edits across three files.

   **NBM carries one named property per score, deliberately.** Add another `Double?` property to
   `NbmEligibilityResult`. Do not collapse them into a `Map<String, Double>`, and do not offer that as
   an option: a named property keeps nullability compiler-checked, where a map makes every read a
   stringly-typed lookup, so a mistyped model name resolves to `null` silently instead of failing to
   compile. The plumbing below is the price of that.

   - `nbm/NbmLimitIncreaseEligibilityEvaluator.kt` — add the constant to the `setOf(...)` in
     `fetchSignUpModelScores`, add a property to `NbmEligibilityResult`, then **populate it at both
     construction sites**: `scores[<the constant>]` on the scored path, and `null` on the early
     return where a cheaper check already failed and no scoring ran. Adding the property without
     assigning it compiles but ships `null` to Taktile forever
   - `nbm/NbmLimitIncreaseTaktileDataFetcher.kt` — add a `@Qualifier` annotation alongside
     `@SignUpPdScore`, then a matching parameter on **both** `produce(...)` declarations — the one on
     the `interface` and the one on the implementing class — and pass it into `InternalModelData`.
     `InternalModelData` is constructed positionally, so name the argument rather than relying on
     order
   - `nbm/TriggerNbmLimitIncreaseTaktileJobHandler.kt` — pass the new value from the evaluator result
     into `dataFetcher.produce(...)`

## Step 4 — Tests (tiers 2, 3, 4 and 5)

> **Fake score discipline — applies to every multi-model fake below.** Key scores by the real model
> names and return a distinct value per model. A fake answering every key identically cannot detect
> the code reading the wrong key, or a typo'd key at all — that bug shipped once. Values must differ
> by at least an order of magnitude (`0.8` vs `0.05`) so a threshold assertion passes for one and
> fails for the other; `0.9` and `0.91` both pass a `> 0.5` check. Pick a third value outside the
> existing ones (e.g. `0.3`).
>
> Read the fake before adding to it — `BmLimitIncreaseTaktileDataFetcherIntegrationTest` for B&M,
> `NbmLimitIncreaseEligibilityEvaluatorIntegrationTest` for NBM. If it answers any key with a
> catch-all, replace that with an explicit entry per model it already serves and return nothing for an
> unrecognised key, so a typo fails instead of resolving. Tell the caller you did and why: it is test
> infrastructure they did not ask you to touch, and the fix is what makes their new test trustworthy.

- `LimitIncreaseTaktileClientTest` — pins the serialized wire contract. Assert the new key appears
  under the right parent object. **For tier 3, an existing test already asserts
  `internal_model_data` by exact map equality**, so adding a score fails it until that expected map
  is updated too. Update the existing assertion; do not only add a new test.
- `LimitIncreaseTaktileTestFixtures` — add the field to the fixture.
- `BmLimitIncreaseTaktileFlowRequestProducerComponentTest` — **tiers 2 and 3 only.** Tier 4 needs no
  change here: this test passes `retailerData` as a whole `mockk`, so declaring a field on the type is
  invisible to it. If you find yourself editing this file for a tier 4 field, you have added something
  to `LimitIncreaseTaktileFlowRequest` or a producer signature that tier 4 does not need.
- `bm/BmLimitIncreaseTaktileDataFetcherIntegrationTest` — asserts the produced request field by
  field, so an added field does not break it on its own. Tier 3 only: it binds a
  `FakeSignUpModelScoreFetcher` because the real one fans out to SageMaker, so add the new model to
  `scoresToReturn`.
- Tier 3, NBM only:
  - `nbm/NbmLimitIncreaseEligibilityEvaluatorIntegrationTest` — its `FakeSignUpModelScoreFetcher`
    holds one settable score per model (`firstOrder30dScore`, `signUpPdScore`). Add a property for
    the new model and reset it in `@Before` alongside the others.
  - `nbm/NbmLimitIncreaseTaktileDataFetcherIntegrationTest` — binds no fake; the score is passed
    straight into `produce(...)`. Add the new argument.
  - `nbm/TriggerNbmLimitIncreaseTaktileJobHandlerIntegrationTest` — stubs the evaluator, so update
    the `NbmEligibilityResult` it returns.

### Tier 5 tests — a new top-level slot touches every request construction site

Tier 5 adds a property to `LimitIncreaseTaktileFlowRequest` itself, so unlike tier 4 it is not
fixtures-only. Every site that constructs the request needs the new argument; enumerate them with
`grep -rn "LimitIncreaseTaktileFlowRequest(" --include='*.kt' .` rather than by compile error. As of
writing that is `LimitIncreaseTaktileTestFixtures`, `LimitIncreaseTaktileClientUnitTest`,
`TriggerBmLimitIncreaseTaktileJobHandlerTest` and
`TriggerNbmLimitIncreaseTaktileJobHandlerIntegrationTest`, plus the two producers.

- `LimitIncreaseTaktileClientTest` — **the top-level key-count test does change for tier 5**, unlike
  tier 4. Update the count and assert the new key at the top level.
- Both `*LimitIncreaseTaktileDataFetcherIntegrationTest`s — assert the value end to end through the
  graph, with fixture data that makes a wrong or defaulted value fail.
- The new producer needs its own test. It has injected dependencies and hits the database, so per the
  `producers` skill that is an integration test.

### Tier 4 tests — two extra modules beyond `backend-net-terms`

A tier 4 field is declared outside `backend-net-terms`, so its tests are too. Both of these fail
until updated, and neither is in the `backend-net-terms` test command:

- `backend-vendor-data-producer` componentTest, `VerificationsVendorRetailerDataProducerTest` — the
  `DbRetailer` mocks are **strict** (`mockk<DbRetailer> { ... }`, not `relaxed`), so an unstubbed
  non-null getter throws rather than returning a default. **Every** mock block needs a stub for the
  new field — there were nine when `paymentTerm` was added. Add the assertion to the full-field test
  as well, not just the stubs.
- `backend-risk` componentTest, `VerificationsVendorTaktileClientTest` — asserts `retailer_data` by
  **exact map equality**, so it fails until the new key is added to the expected map. It also
  constructs `VerificationsVendorRetailerData` in `REQUEST_DATA`; set a deliberate value there too.
  For a nullable field the constructor compiles without it, and the assertion then compares null to
  null and passes while testing nothing. This is the post-order IDV wire contract; treat a failure
  here as the test correctly reporting that another flow's payload changed.

In `backend-net-terms`, the tier 4 changes are fixtures-only:

- `LimitIncreaseTaktileTestFixtures` — add the field **inside** the nested
  `VerificationsVendorRetailerData(...)` block, not at the request's top level.
- `LimitIncreaseTaktileClientTest` — assert the key under `retailer_data`. **The top-level key-count
  test must not change for tier 4** — it is still eight keys. If you find yourself editing that
  count, you have put the field at the top level and mis-tiered the change; go back to Step 3.
- Reading the nested map needs no cast: use
  `assertThat(...data["retailer_data"]).asInstanceOf(InstanceOfAssertFactories.MAP).containsEntry(...)`.
  A neighbouring test uses `@Suppress("UNCHECKED_CAST")` with a raw cast — do not copy it. `AGENTS.md`
  prohibits adding `@Suppress`.
- `bm/BmLimitIncreaseTaktileDataFetcherIntegrationTest` and
  `nbm/NbmLimitIncreaseTaktileDataFetcherIntegrationTest` — assert the value through
  `request.retailerData.<field>`. Set a **distinct non-default** value on the test retailer
  (`RetailerUserTester.Factory.create(...)` takes `paymentTerm`, defaulting to `NET60`) so a producer
  returning a constant or the column default fails instead of passing. Use a different value in each
  of the two tests.

## Step 5 — Field contract handoff (every tier)

Always produce this — it is the actual deliverable. The only failure so far was a _type_ mistake,
because nobody stated the type.

- **name** — the exact wire key
- **type** — derived from the Kotlin declaration, per the table below. Keys inside a vendor report
  are the exception; see below
- **nullable** — the Kotlin type is `Double?` or equivalent, so the JSON value may be `null`
- **always present in the payload** — true only when the parent object is non-null; check the parent
  rules below before claiming it
- **parent object** it sits under
- **all three flows** — `bm-3m-plus-initial-limit-xp` (B&M Pop 1), `bm-500k-3m-initial-limit-xp`
  (B&M Pop 2), `nonbm-initial-limit-xp` (NBM)
- **`null` does not mean "safe"** — the consuming rule must not read a missing value as satisfying
  its filter
- **tier 4 only: the other three flows.** Post-order IDV, Faire Pay and Creditsafe gained the same
  key, so send one contract naming all four consumers rather than describing a limit-increase change.
  Flag any pre-existing key of the same name meaning something else: `order_data.payment_term` already
  exists in the post-order payload and carries that order's term, not the retailer's default

| Kotlin                 | JSON type                          | include `"null"`? |
| ---------------------- | ---------------------------------- | ----------------- |
| `Double` / `Double?`   | number                             | only the `?` form |
| `Int`, `Long`          | integer                            | only the `?` form |
| `String` / `String?`   | string                             | only the `?` form |
| `Boolean` / `Boolean?` | boolean                            | only the `?` form |
| enum                   | string — Gson writes the enum name | only the `?` form |
| `Map<String, Any?>?`   | object                             | yes               |
| `List<T>`              | array                              | no                |
| Wire message           | object with snake_case sub-keys    | only the `?` form |

A **Wire message** (a `Message` subclass such as `FaireMoney` or `ReportedStoreCreationTime`) is
serialized by the `@ForTaktile` Gson's wire adapter factory, so it lands as a nested object rather
than a scalar. Sub-keys are snake_case unless the proto carries a `WebApiPropertyNameFormatOption`.
Decide deliberately whether to ship the whole message or one field off it — `FaireMoney` carries
`amountCents`, `currency` and `originalAmountCents`, and `retailer_data.currency` may already supply
the currency — and give the owner the sub-key list either way.

The `@ForTaktile` Gson sets `serializeNulls`, so a null ships as an explicit `null` rather than being
dropped — and a nullable field therefore still belongs in `required`, carrying `"null"` in its type
union — **provided its parent is non-null.** That holds for `ownerData`, `retailerData`,
`businessIdentifierData`, `externalConnectionsData`, and `internalModelData`. Two parents break it,
and the owner must be told when the field sits under one:

- `networkInformationData` is itself nullable. When it is null the whole object serializes as `null`,
  so a field inside it has no key at all — do not describe it as always present.
- `storesData` is a list. A field inside it appears once per store, and not at all for a retailer
  with no stores.

**Keys inside a vendor report have no Kotlin declaration at all.** `creditsafeReport`,
`experianConsumerFullProfile`, and `experianCommercialFullProfile` are `Map<String, Any?>` holding a
vendor's parsed JSON, so the table above describes the map, not the key you were asked about:

- **Do not derive the type from Kotlin — there is nothing to derive it from.** Take it from an
  observed payload or the vendor's documentation and say which. With neither, state that the type is
  unconfirmed and ask the owner to check a real payload. Never guess.
- **`serializeNulls` does not reach inside these maps.** The keys are whatever the vendor sent, so one
  can be missing entirely rather than present-and-null: not always present, not necessarily
  `required`. Each report field is itself nullable — null when that pull was not performed — so the
  whole report can serialize as `null` with no keys inside it.

Two things worth telling the owner unprompted:

- If their schema sets `additionalProperties: false` on the parent object, the schema must be
  updated **before** this merges, and a future model rotation becomes a coordinated change.
- Doubles below `1e-3` serialize in scientific notation (`4.0E-4`). Valid JSON, but worth confirming
  their rule engine reads it as a number — for a probability score those are exactly the low values
  a `>` threshold is meant to pass.

## Step 6 — Verify

```bash
bazel test --local_test_jobs=1 //backend/backend-net-terms/src/test/kotlin/com/faire/net_terms/limit_increase/... \
  //backend/backend-net-terms/src/componentTest/kotlin/com/faire/net_terms/limit_increase/... \
  //backend/backend-net-terms/src/integrationTest/kotlin/com/faire/net_terms/limit_increase/...
bazel build //backend/backend-net-terms/src/main/kotlin:detekt.main_root
```

**Tier 4 additionally** — the `backend-net-terms` command above does not cover the modules where a
tier 4 field is declared and asserted, so it passes while two other modules are broken:

```bash
bazel test --local_test_jobs=1 \
  //backend/backend-vendor-data-producer/src/componentTest/kotlin/... \
  //backend/backend-risk/src/componentTest/kotlin/com/faire/idv/...
bazel build //backend/backend-risk/backend-risk-api/src/main/kotlin:detekt.main_root \
  //backend/backend-vendor-data-producer/src/main/kotlin:detekt.main_root
```

Also build the consumers, so a missed construction site fails now rather than in CI:

```bash
bazel build //backend/backend-risk/src/main/kotlin:backend_risk \
  //backend/backend-payments/src/main/kotlin:backend_payments
```

Use `--local_test_jobs=1`. Running these itest targets in parallel starts several in-process MySQL
instances at once and some lose the race, failing in ~2s with an `svcinit` panic. That is contention,
not a real failure — re-run serially before investigating.

## Step 7 — Open the PR (tiers 2–5)

Tier 1 changes no code, so there is no PR. Otherwise open one **only after Step 6 passes**:

- Base it on `main`, not `green`, and fill in the repo's PR template.
- Put the Step 5 field contract in the description — the schema owner reads the PR, not a chat reply.
- Draft it whenever it is blocked on someone else, naming who and for what. Tier 4 always is.
- Tier 5: state the cost finding.
- Do not mark it ready while a named owner has not confirmed.

## Why no schema

The Taktile input schema is not in this repo — the flow slugs appear only in Kotlin, and there is no
schema file anywhere. It lives in Taktile's workspace. `TaktileServiceApi` exposes only
`triggerFlow`, `getAsyncDecisionStatus`, `getDecisionDetails`, `listNodeResults`, `listCases`,
`getCaseById`, `getFiles`, and `uploadFile` — no schema endpoints — so it cannot be read or written
from here. A human with Taktile access applies the change. This skill's job is to make sure they are
told the right facts.
