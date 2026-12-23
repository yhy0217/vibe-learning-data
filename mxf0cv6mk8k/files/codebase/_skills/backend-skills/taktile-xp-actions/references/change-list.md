# Actions: closed change list and tests

All paths are under `backend/backend-net-terms/src/main/kotlin/com/faire/net_terms/limit_increase/`.
`<XP>` is from the shared contract; the storage layer added `TaktileWorkflowType.<XP>_LIMIT_INCREASE`
with fail-closed placeholders in the two exhaustive `when`s below.

## Edits

**1. Tag: `LimitIncreaseAdminCommentTags.kt`**

- 🟢 Add `private const val <XP>_BASE = "<tag base from the doc>"`. In `getTagOrNull`, replace the
  storage placeholder (`TaktileWorkflowType.<XP>_LIMIT_INCREASE -> return null`) with
  `TaktileWorkflowType.<XP>_LIMIT_INCREASE -> <XP>_BASE`.
- 🟡 Flow-specific suffixes, or a third decision: add the value to `Decision` (e.g. `NO_CHANGE`) and
  give this flow its own suffix per decision. Existing flows keep `_approve` / `_reject` exactly and
  never produce the new decision. `getTagOrNull` keeps returning `null` for combinations a flow
  doesn't define, so the handler aborts instead of mis-tagging.

**2. Currency: `ApplyLimitIncreaseDecisionJobHandler.isCurrencySupported`**

- Replace the placeholder (`TaktileWorkflowType.<XP>_LIMIT_INCREASE -> false`) with the doc's
  currencies, e.g. `currency == CurrencyUnit.USD`.
- 🟡 For a currency beyond USD/CAD, confirm `LimitsCalculator.convertAmountByConversionFactor` has a
  rate for it (`limitConversionRates`), and tell Ops about the round-up.

**3. Decision mapping: `ApplyLimitIncreaseDecisionJobHandler.handle`**

- 🟢 No change: approve iff recommended > current.
- 🟡 Third outcome: compute it only for flows that define it in `LimitIncreaseAdminCommentTags`.
  Keep it comment-only, through the same `retailerCommentService.addComment` call as reject, and
  record it as `limitIncreaseApplied = false`. The rule that tells "no change" from "reject" comes
  from the doc (for example "Taktile sent 0 → reject; an amount ≤ the current limit → no change").

**4. Extra output field: `LimitIncreaseOutputNodeParser`, `ApplyLimitIncreaseDecisionJob`,
`FetchLimitIncreaseDecisionDataJobHandler.publishApplyJobIfLive`**

- 🟢 Nothing to change if the flow's output node emits `taktile_proposed_credit_limit_usd_cents` as
  non-negative integer USD cents. Tell Ops to set this in Taktile.
- 🟡 Extra output field (rejection reason, explicit decision):
  - add a `const val <NAME>_FIELD_NAME` and a `parse<Thing>OrNull` function to the parser, null-safe
    like `parseRecommendedLimitCentsUsd`
  - add a **nullable property with a default of `null`** to `ApplyLimitIncreaseDecisionJob`, so jobs
    already queued before the deploy still deserialize
  - set it in `publishApplyJobIfLive`, and read it in the handler
  - run the `backwards-compat-review` skill on the job change

**5. Comment text: the three strings in `ApplyLimitIncreaseDecisionJobHandler.handle`**

The `changePaymentTerm` comment, the `setTermsLimit` comment and the reject `addComment` comment.
Keep `$tag` as the **first token**, because queues and DS search for it. Keep the amounts in the
text. If the text differs by flow, branch on `context.workflowType`. Existing flows' text stays
unchanged.

**6. Guards: `ApplyLimitIncreaseDecisionJobHandler`**

- Increase-only already exists and stays as it is.
- 🟡 Max limit (none exists today): add a private
  `maxRecommendedLimitCentsUsdOrNull(workflowType: TaktileWorkflowType): Long?` beside
  `isCurrencySupported`, with an exhaustive `when` that returns `null` for existing flows (so they
  keep their behaviour). Check `job.recommendedLimitCentsUsd` against it **before** `claimAttempt`.
  Over the cap → `logger.error` plus `JobRun.abort`, with no writes: an amount over the cap means the
  Taktile rule is misconfigured, so it must alert rather than clamp quietly. Clamp instead only when
  the approved **Proposed approach** of **What happens after Taktile decides** says so.
- 🟡 Already-on-terms only: for that flow, skip the NET60 move and take the reject (or no-change)
  path when `context.isOnNetTerms` is false. Don't remove the move for other flows.
  `setTermsLimit` refuses a positive limit for a retailer who is not on a net term, so "approve
  without the move" is not possible.

**7. Per-XP kill switch (only when the settings layer created `ENABLE_TAKTILE_<XP>_APPLY_<yymmdd>`)**

In `ApplyLimitIncreaseDecisionJobHandler.handle`, the workflow type is known only once the decision
row is loaded, so check right after the `ApplyContext` load: a private
`perXpKillSwitchOrNull(workflowType): FeatureToggleSetting<Boolean, Token<RETAILER>>?` with an
exhaustive `when` (`null` for existing flows), and skip without writes when the toggle is off for the
retailer. Other flows never read it.

## Tests

1. **`ApplyLimitIncreaseDecisionJobHandlerIntegrationTest`**
   (`backend/backend-net-terms/src/integrationTest/kotlin/com/faire/net_terms/limit_increase/`).
   Replace the storage layer's "skipped" case for `<XP>_LIMIT_INCREASE`, then add cases for the flow
   by copying existing ones and seeding the new workflow type and slug:
   - approve with the flow's tag (copy `applies recommended limit on the happy NBM path with approve hashtag`)
   - reject below and equal to the current limit (copy the two `records reject admin comment when recommended is …` cases)
   - an unsupported currency is skipped (copy `skips CAD retailer for B&M workflow (currency unsupported)`)
   - the NET60 move, if the XP admits retailers not on terms, or the already-on-terms-only path
   - every 🟡 behaviour added: over-cap aborts with the limit unchanged and no comment (drain the
     two expected error logs with `TestErrorAppender.removeLastMessageContaining`, as the legacy-B&M
     abort case does, or the rule fails the test); no-change
     writes its tag and leaves the limit unchanged; a new reason appears in the comment; the per-XP
     kill switch off skips
   - for a live edit: the changed behaviour, and the existing flows' cases still pass unchanged
2. **`LimitIncreaseAdminCommentTagsTest`** (`src/test/.../limit_increase/`). Replace the storage
   layer's null case with one asserting every decision's exact tag for the new flow. The existing
   cases pass unchanged.
3. If edit 4 changed: `LimitIncreaseOutputNodeParserTest` (null, missing, wrong type), and a case in
   `FetchLimitIncreaseDecisionDataJobHandlerIntegrationTest` asserting the published apply job
   carries the new value.
