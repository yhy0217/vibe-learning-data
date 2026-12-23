# Existing entry points a new XP may hook onto (Mode A)

Checked against the code on 2026-10-16. All three publish sites are in
`backend/backend-risk/src/main/kotlin/com/faire/risk/`. `backend-risk` already depends on
`backend_net_terms_api` and `backend_net_terms_settings`, so a hook here needs no `BUILD.bazel`
change. For timing, volume and design questions, see the feature guide's
`references/trigger-points.md`.

## 1. NBM sign-up initial limit: Mode A

|                       |                                                                                                                                                                                                                                     |
| --------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **When it fires**     | After a non-brick-and-mortar North American retailer signs up. `RetailerSignupOrchestrator.maybePublishNonBMNAMRetailerInitialLimitJob` (`backend-users`) publishes `NonBMNAMRetailerInitialLimitJob`; its handler is the hook site |
| **Hook site**         | `NonBMNAMRetailerInitialLimitJobHandler.handle`, at the top, straight after the existing `if` that publishes `TriggerNbmLimitIncreaseTaktileJob`                                                                                    |
| **Transaction**       | None. This is a background job, so sign-up latency is unaffected                                                                                                                                                                    |
| **Live XP here**      | NBM (`TAKTILE_NBM_LIMIT_INCREASE_XP_260420`). Run Step 1's overlap check                                                                                                                                                            |
| **Trigger-site test** | `backend/backend-risk/src/integrationTest/kotlin/com/faire/risk/NonBMNAMRetailerInitialLimitJobHandlerNbmTriggerIntegrationTest.kt` (on 2026-10-16 in `backend_risk_integration_test_shard_1`)                                      |

The edit is a separate `if` for the new XP. Do not nest it inside the NBM `if`, and do not reuse
NBM's bucket variable, because the two XPs ramp independently.

The new test cases call `retailerUserTesterFactory.signUp(country = "US", businessType = "ONLINE ONLY", …)`
under `@RunJobs`, then assert on `jobPublisher.publishedJobs<Trigger<Flow>LimitIncreaseTaktileJob>()`.
Configure the new XP with `settingsMutator.writeConfiguration(…) { abTest(false, true) { traffic = percent(100L); treatmentRatio = percent(100L) } }`
inside the test, not in the shared `@Before`, so the existing NBM cases stay untouched.

## 2. B&M sign-up limits (where B&M Pop 2 hooks in): Mode A

|                       |                                                                                                                                                                                                                                                                           |
| --------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **When it fires**     | During sign-up, when a brick-and-mortar retailer qualifies for terms and gets its sign-up limit                                                                                                                                                                           |
| **Hook site**         | `RealLimitsCalculator.setSignUpLimits`, in the `retailer.qualifiedForTerms == true && isBrickAndMortar(request.businessType)` branch, inside `transactor.callPrimary { session -> … }`, straight after the existing `TriggerBmLimitIncreaseTaktileJob` publish            |
| **Transaction**       | Inside a read-write transaction, on the **synchronous** sign-up path. Publishing here is safe because `RealJobPublisher` sends the job only if the transaction commits. Add nothing but the bucket check and the publish: no query, no model call, no other settings read |
| **Live XP here**      | B&M Pop 2. Its publish has no bucket check. The new XP's publish **must** have one                                                                                                                                                                                        |
| **Trigger-site test** | `backend/backend-risk/src/integrationTest/kotlin/com/faire/risk/RealLimitsCalculatorBmTriggerIntegrationTest.kt`                                                                                                                                                          |

The retailer token here is `retailerToken.toToken()`; copy the existing publish's argument
expression rather than writing a new one.

## 3. B&M Pop 1 Experian credit pull: STOP

`credit_information/RealOnboardingSignupCreditService.pullCreditReport`. The Pop 1 XP
(`RiskSetting.EXP_BM_POP_1_USE_TAKTILE_INSTEAD_OF_EXPERIAN_062926`) decides whether Experian runs at
all: Treatment publishes Pop 1 instead of Experian, and Control runs Experian and also publishes Pop 1
with `forceShadowMode = true`. Any new XP here changes that, so it must be designed with Eng (Mode
C), even when the doc's **When they're sent to Taktile** approach calls it an existing trigger.

## Not built: every other trigger is Mode C

There is no LI entry point for: an Admin2 comment or hashtag, a cadence or SQL list, the chatbot, a
payment, first order, or an IDV response. The first-order and IDV-response Taktile triggers exist
but belong to the IDV flows, and a limit-increase XP hooks onto them only as Mode C, from an approach
Ops and Eng have designed together.
