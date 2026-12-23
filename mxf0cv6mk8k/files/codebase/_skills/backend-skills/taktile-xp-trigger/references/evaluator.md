# Layer 4: the eligibility evaluator

Used by `taktile-xp-trigger` Step 2. Layer 3 (`taktile-xp-input-schema`) has already fixed the
fetcher's shape. When it is **passed in**, the evaluator scores the sign-up pipeline and returns the
PD score with its verdict; otherwise it returns the verdict alone. If the shape and the rules
disagree (**passed in**, but no rule scores a sign-up model), STOP: layer 3 read the doc wrongly.

## 2a. Classify every row of the **Who's included** rules table

Skip placeholder rows (italic `e.g.` rows and `…`). Use the feature guide's
`references/eligibility-criteria.md` and the code:

- 🟢 **existing**: the rule is an implemented criterion (same data, same meaning) in an evaluator.
  As in discover's classification rules, a different threshold or value list is still 🟢: copy the
  check with a new constant (2b, rung 3)
- 🟡 **new, from data we already load**: a column on `DbRetailer`, or a query on our own database the
  evaluator can make inside its read-only transaction
- 🔴 **new data**: a model score that `SignUpModelScoreFetcher` does not already return, a vendor
  call, or anything not in our database at trigger time. Build it only as the approved **Who's
  included** **Proposed approach** describes (where the data comes from, when it is loaded, where the
  check runs). If the approach does not say, STOP and ask Ops and Eng to settle it in the doc

If your class disagrees with the row's **Existing or new check** cell (the doc says "existing" but no
evaluator implements that criterion), STOP and ask Ops and Eng to correct the doc rather than
choosing. A row marked existing whose threshold or value list differs from the code is not a
disagreement.

## 2b. Reuse, in this order. Take the first rung that fits

1. **The rules table is exactly an existing XP's rule set** (same rules, same thresholds): the
   handler injects that XP's evaluator. Write no evaluator. The layer's result has exactly
   `no change needed` as its first line, so `taktile-xp-build` drops layer 4, and the hand-back on
   the lines after it (2d), which build forwards to layer 5. Record for the PR description that the
   two XPs now share one evaluator, so a later Mode B change to either needs Ops and Eng to agree in
   the doc how to split it.
   - `NbmLimitIncreaseEligibilityEvaluator`: `evaluate(retailerToken): NbmEligibilityResult`. Its
     score is the one **passed in** uses. It returns no other score, so it cannot serve a `produce`
     signature with extra score parameters.
   - `BmTaktileLimitIncreaseEligibilityEvaluator`:
     `evaluate(retailerToken, population: BmPopulation): BmEligibility`. Reusing it ties the new XP
     to one B&M cohort's rules; the doc's rules must match `POP_1` or `POP_2`, and the hand-back
     names which. It scores no model, so it cannot serve **passed in**.
2. **Otherwise**, write `<Flow>LimitIncreaseEligibilityEvaluator` in
   `backend/backend-net-terms/src/main/kotlin/com/faire/net_terms/limit_increase/<flow>/`, shaped
   like `BmTaktileLimitIncreaseEligibilityEvaluator` plus `BmEligibility`:
   - a verdict type `<Flow>Eligibility` (`Eligible` / `Ineligible(reason)`) in the same file
   - `@Singleton internal class` with `fun evaluate(retailerToken: Token<RETAILER>)`, returning
     `<Flow>Eligibility`. For **passed in** it returns
     `<Flow>EligibilityResult(eligibility: <Flow>Eligibility, signUpProbabilityOfDefault: Double?)`
     instead, shaped like `NbmEligibilityResult`
   - all database checks inside **one** `transactor.callPrimaryReadOnly`, cheapest first, chained
     with `?:`
   - any model score last and **outside** the transaction, through `SignUpModelScoreFetcher`, as
     `NbmLimitIncreaseEligibilityEvaluator.evaluate` does. For **passed in**, ask the same
     `fetchScores` call for `LimitIncreaseTaktileFlowRequest.NAM_BM_SIGNUP_PD_MODEL_NAME` too, so one
     pipeline run serves both, and return it (null when a cheaper check ruled the retailer out). Do
     the same for each extra score parameter in layer 3's `produce` signature (a tier 3 field), one
     `Double?` property each
   - thresholds as `private const val`, unless the settings layer created a setting for them (the
     **Rollout & monitoring** **Proposed approach** names it)
   - a private check takes the column values it reads (`termsLimitCents: Long?`), not `DbRetailer`:
     detekt's `MustHaveTypedSessionWithDbEntity` rejects a `DbEntity` parameter without a session
     first. The B&M evaluator's own private checks are baselined, so don't copy their signatures
3. **For each check inside that evaluator**:
   - Country US only, reported creation time with `OPENING_SOON` and `STARTED_THIS_YEAR` excluded,
     any soft-credit-check consent, any Open-with-Faire application: call
     `BmEligibilityChecks.checkCountry` / `checkReportedCreationTime` / `checkSccConsent` /
     `checkOwfApplication` and map the result: `?.let { <Flow>Eligibility.Ineligible(it.reason) }`.
     Do not copy them. A different value list for one of these is the unavoidable copy: a private
     check with its own constant, copied from the helper and listed for the reviewer. NBM's own OwF check
     differs slightly (`stateByRetailerToken != null` lets a row with a NULL state through);
     `checkOwfApplication` is the stricter one, so prefer it and mention the difference if the doc
     says "same as NBM".
   - A country set other than US: a private check with its own set, copied from
     `NbmLimitIncreaseEligibilityEvaluator.checkCountry`. Note it for the reviewer as a copy.
   - Any other existing rule (business type, annual sales, terms limit, Faire Direct, brand-written
     orders, first-order score): these are `private` in `NbmLimitIncreaseEligibilityEvaluator`, so
     copy the function body, with the doc's threshold as a new `private const val` when it differs.
     List every copied function in the PR description as "copied from
     `NbmLimitIncreaseEligibilityEvaluator.<name>`". The shared predicate library that would remove
     these copies is deferred work.
   - A 🟡 new rule: a private check written in the same style, with a plain reason string.

**Size.** The evaluator is one class, and a class never splits across PRs, so it is one layer however
long it runs (NBM's is about 258 lines). Keep it short by calling `BmEligibilityChecks` instead of
copying. If it is over ~150 production lines, say so in the reviewer notes, so `taktile-xp-build`
flags the single-class layer to the reviewer instead of splitting it.

## 2c. Tests

Load `kotlin-testing`. One test per rule: one retailer just inside the threshold,
one just outside. Add one all-pass case.

- Database-only evaluator: component test
  `backend/backend-net-terms/src/componentTest/kotlin/com/faire/net_terms/limit_increase/<flow>/<Flow>LimitIncreaseEligibilityEvaluatorComponentTest.kt`,
  modelled on `bm/BmTaktileLimitIncreaseEligibilityEvaluatorComponentTest` (`BackendComponentTestRule`).
  Add a `BUILD.bazel` copied from `componentTest/.../limit_increase/bm/BUILD.bazel`'s
  `kt_jvm_backend_h2_component_test_faire` target, named
  `backend_net_terms_limit_increase_<flow>_component_test`, without the `exclude`.
- Evaluator that scores a model: integration test
  `integrationTest/.../limit_increase/<flow>/<Flow>LimitIncreaseEligibilityEvaluatorIntegrationTest.kt`,
  modelled on `nbm/NbmLimitIncreaseEligibilityEvaluatorIntegrationTest` and its
  `FakeSignUpModelScoreFetcher`. Follow the fake-score rules in `add-taktile-limit-increase-field`
  Step 4: distinct values per model, no catch-all key. For **passed in**, assert the returned
  `signUpProbabilityOfDefault` in the all-pass case, and that it is null when a database check fails.

## 2d. The hand-back for layer 5

Return one of these, which `handler.md` turns into the handler's eligibility step:

- **No evaluator** (empty rules table): first line exactly `no change needed`, then `no evaluator`.
- **A new evaluator:** the files changed, then `<Flow>LimitIncreaseEligibilityEvaluator`, its
  `evaluate` signature, and its return type (`<Flow>Eligibility`, or `<Flow>EligibilityResult` for
  **passed in**).
- **A reused evaluator:** first line exactly `no change needed`, then the reused class
  (`NbmLimitIncreaseEligibilityEvaluator`, or `BmTaktileLimitIncreaseEligibilityEvaluator` with its
  `BmPopulation` value on the next line).

When layer 4 is dropped, `taktile-xp-build` forwards the lines after `no change needed` to layer 5.
