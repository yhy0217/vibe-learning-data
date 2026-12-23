# Layer 5: the trigger handler

Used by `taktile-xp-trigger` Step 3b. The handler calls what layers 3 and 4 built, so it takes both
calls from their hand-backs, never from an existing handler:

- **Layer 3** (`taktile-xp-input-schema`): the fetcher interface, its shape (**not sent**,
  **passed in** or **scored in graph**) and its exact `produce` signature.
- **Layer 4** (`evaluator.md`): no evaluator, a new `<Flow>LimitIncreaseEligibilityEvaluator`, or a
  reused NBM or B&M evaluator, with its `evaluate` signature, its result type and, for B&M, the
  `BmPopulation`.

`taktile-xp-build` passes both in. Layer 4's hand-back is the lines after `no change needed` when
build dropped layer 4 (no evaluator, or a reused one). Called by build with no layer-4 hand-back, or
with `no change needed` and nothing after it, STOP and ask build for it: never guess between "no
evaluator" and a reused one. Run standalone, read them from the branches below this one: the
`produce` declaration in `<flow>/<Flow>LimitIncreaseTaktileDataFetcher.kt`, and the `evaluate`
declaration in `<flow>/`. If `<flow>/` has no evaluator, redo `evaluator.md` 2a–2b without writing
anything, to tell "no rules" from a reused evaluator. If the two disagree (the fetcher is
**passed in** but the evaluator returns no score), STOP: fix the lower layer first.

## The file

`backend/backend-net-terms/src/main/kotlin/com/faire/net_terms/limit_increase/<flow>/Trigger<Flow>LimitIncreaseTaktileJobHandler.kt`.
Take its structure from `nbm/TriggerNbmLimitIncreaseTaktileJobHandler.kt`, with **the comments
removed**. Inject the fetcher layer 3 named and the evaluator layer 4 named (none when there is no
evaluator). Keep the steps in this order; each one is a safety property a reviewer checks:

1. `settings.selectBucket(TAKTILE_<XP>_XP_<yymmdd>, retailerToken).isExperimentBucket()`, else skip.
   This runs before the assignment is recorded, so retailers outside the traffic cut never get an
   assignment event.
2. 24-hour re-trigger guard: `TaktileDecisionQueries.findRecentVendorDecisionId` with
   `TaktileWorkflowType.<XP>_LIMIT_INCREASE`, inside `transactor.callPrimaryReadOnly`.
3. The eligibility check, from layer 4's hand-back (table below). Omit this step when there is no
   evaluator.
4. `settings.getAndRecordAssignment(retailerToken, TAKTILE_<XP>_XP_<yymmdd>)`.
5. Skip CONTROL when `TAKTILE_<XP>_SEND_CONTROL_TO_TAKTILE_<yymmdd>` is off.
6. Mode: LIVE iff TREATMENT and `USE_TAKTILE_<XP>_DECISION_<yymmdd>` is on, else SHADOW.
7. `val xpBucketing = "<XP>_LIMIT_INCREASE|${arm.name}|${workflowMode.name}"`. The first segment is
   `TaktileWorkflowType.<XP>_LIMIT_INCREASE.name`, as in the live `NBM_LIMIT_INCREASE|…` and
   `BM_LIMIT_INCREASE|…` strings: DS joins `xp_bucketing` to `taktile_decisions.workflow_type`. For
   `Sales Book PLI` that is `SALES_BOOK_PLI_LIMIT_INCREASE|TREATMENT|SHADOW`.
8. `dataFetcher.produce(...)` with layer 3's signature (table below), then
   `client.triggerLimitIncreaseWorkflow(retailerToken, LimitIncreaseWorkflowType.<XP>, request)`.
   **Outside any transaction.**
9. `transactor.callPrimary { factory.create(... TaktileWorkflowType.<XP>_LIMIT_INCREASE,
completionStatus = PENDING, workflowMode, experimentArm = arm) }`.

## Handler step 3: the eligibility check

By what layer 4 handed back:

- **No evaluator** (empty rules table): no step 3.
- **`<Flow>LimitIncreaseEligibilityEvaluator` returning `<Flow>Eligibility`:**
  `val eligibility = evaluator.evaluate(retailerToken)`; skip when
  `eligibility is <Flow>Eligibility.Ineligible`.
- **`<Flow>LimitIncreaseEligibilityEvaluator` returning `<Flow>EligibilityResult`** (with score):
  `val eligibilityResult = evaluator.evaluate(retailerToken)`; skip when
  `eligibilityResult.eligibility is <Flow>Eligibility.Ineligible`.
- **Reused `NbmLimitIncreaseEligibilityEvaluator`** (with score): as above, with
  `NbmEligibility.Ineligible`, exactly as the NBM handler does.
- **Reused `BmTaktileLimitIncreaseEligibilityEvaluator`:**
  `val eligibility = evaluator.evaluate(retailerToken, BmPopulation.<POP>)`, with the cohort layer 4
  named; skip when `eligibility is BmEligibility.Ineligible`.

Put the reason in the skip message when the verdict carries one.

## Handler step 8: the `produce` call

By layer 3's shape, always with named arguments:

- **Not sent** or **scored in graph:**
  `dataFetcher.produce(retailerToken = retailerToken, xpBucketing = xpBucketing)`.
- **Passed in:**

  ```kotlin
  dataFetcher.produce(
      retailerToken = retailerToken,
      xpBucketing = xpBucketing,
      signUpProbabilityOfDefault = eligibilityResult.signUpProbabilityOfDefault,
  )
  ```

  plus one named argument per extra score parameter in layer 3's signature, from the property of
  the same name on the result.

**Passed in** needs an evaluator that returns the score (a "with score" case above). A reused NBM
evaluator's score is ignored unless the shape is **passed in**.

## Names

Rename every NBM name, and every `NBM` in the `JobRun` messages, to the new XP. Do **not** copy the
B&M handler's extras (`bmPopulation` on the job, `forceShadowMode`, writing
`LimitIncreaseDecisionMetadata` at trigger time) unless the approach asks for them. Reusing the B&M
evaluator does not bring them in: the population is the constant layer 4 named.
