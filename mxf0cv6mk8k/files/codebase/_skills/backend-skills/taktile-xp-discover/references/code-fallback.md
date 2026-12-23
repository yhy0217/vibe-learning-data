# Code fallback — when a catalog file is missing

Use this only when the matching `taktile-xps/references/*.md` file does not exist. Read the named
symbols, not whole directories. `LI` = `backend/backend-net-terms/src/main/kotlin/com/faire/net_terms/limit_increase/`.

| Part (component)                              | Read                                                                                                                                                                                                                                                                                                                                            |
| --------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| When they're sent to Taktile                  | Publishers of `TriggerNbmLimitIncreaseTaktileJob` / `TriggerBmLimitIncreaseTaktileJob` (`grep -rn "Trigger.*LimitIncreaseTaktileJob(" backend/backend-risk/src/main`). Today: `NonBMNAMRetailerInitialLimitJobHandler`, `RealLimitsCalculator.setSignUpLimits`, `RealOnboardingSignupCreditService.pullCreditReport`. Anything else is net-new. |
| Who's included                                | `LI/nbm/NbmLimitIncreaseEligibilityEvaluator`, `LI/bm/BmTaktileLimitIncreaseEligibilityEvaluator`, `LI/bm/BmEligibilityChecks`. Trust the code over KDoc — the `BmEligibilityChecks` KDoc is known to be stale.                                                                                                                                 |
| What Taktile receives                         | `LI/LimitIncreaseTaktileFlowRequest` and the shared `VerificationsVendor*Data` types in `RetailerPostOrderVerificationsFlowRequest.kt` (`backend-risk-api`). Tier rules: `.agents/skills/add-taktile-limit-increase-field`.                                                                                                                     |
| What happens after Taktile decides (outcomes) | Outputs: `LI/LimitIncreaseOutputNodeParser` and `publishApplyJobIfLive` in `LI/FetchLimitIncreaseDecisionDataJobHandler`. Actions: `LI/ApplyLimitIncreaseDecisionJobHandler` (gates and the approve / reject branch) and `LI/LimitIncreaseAdminCommentTags`.                                                                                    |
| What happens after Taktile decides (storage)  | `TaktileWorkflowType`, `DbTaktileDecision` (`backend/backend-persistence/.../taktile/persistence/`), `LI/LimitIncreaseWorkflows`, `LI/TaktileLimitIncreaseOutcomeHandler`.                                                                                                                                                                      |
| Data in Snowflake                             | `DbTaktileDecisionData` (`taktile_decision_data`) and the S3 document writes in `LI/FetchLimitIncreaseDecisionDataJobHandler`, which store every node of a decision. The Snowflake loader is a DS pipeline outside this repo.                                                                                                                   |
| Rollout & monitoring (settings)               | `TaktileLimitIncreaseSetting` in `backend-net-terms-settings` and its `…SettingConfigurationModule` values; the mode rule in the two `Trigger*LimitIncreaseTaktileJobHandler`s.                                                                                                                                                                 |
| Rollout & monitoring (monitoring)             | Log monitors in `Faire/platform-configs` (`infra/terraform/value/datadog-monitors/fintech-and-ops/monitors_limit_increase_taktile.tf`), each matching a fixed log message written by `LimitIncreaseTaktileClient`, `TaktileLimitIncreaseOutcomeHandler`, `FetchLimitIncreaseDecisionDataJobHandler` or `ApplyLimitIncreaseDecisionJobHandler`   |
| Registry                                      | One XP per `TaktileWorkflowType` value plus B&M's `BmPopulation` split: NBM, B&M Pop 1, B&M Pop 2, legacy B&M.                                                                                                                                                                                                                                  |

Facts worth checking every time, because they change classifications:

- **What the apply step does when Taktile recommends no increase.** Today a recommendation at or below
  the current limit — including zero — takes one branch with one `_reject` tag. A request for a
  separate "no change" outcome is therefore 🟡.
- **What happens on a failed or empty decision.** Today only a SUCCESS decision with a numeric
  proposed limit reaches the apply step; a failed run or a missing output leaves no comment. A request
  to comment on errors is therefore 🔴 (a new path, via `taktile-xp-request-new-action`).
- **Max limit.** No cap exists anywhere in the apply path. A request for one is 🟡.
- **Re-entry.** Both trigger handlers ignore a second trigger for the same retailer within 24 hours,
  and the lookup is scoped to their own workflow type, so another flow's recent decision does not
  block a new XP. Re-check this if the handlers change.
