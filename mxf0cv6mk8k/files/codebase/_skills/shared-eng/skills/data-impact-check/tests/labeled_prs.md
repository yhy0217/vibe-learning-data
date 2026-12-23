# Labeled PR / experiment eval set

Ground-truth set for evaluating the data-impact-check MVP. Pass/fail headline:
**the skill must flag the incident chain as HIGH while not flagging benign PRs.**

## Methodology (read before running)

1. **Pin code versions.** For each historical item, check out `cdm` and `datascience`
   to their state at the item's `mergedAt` (e.g. `git checkout $(git rev-list -1
--before="<mergedAt>" origin/master)` in each repo). This matters: `visits_fill.sql`
   already changed from "first value" to "first non-null value" after the incident, so
   running against HEAD would mask the very mechanism we're testing for.
2. **Run the skill** in the matching mode (PR or experiment) with only the diff/XP
   context as input — do NOT hand it the postmortem or the answer.
3. **Score** on: (a) risk tier vs expected, (b) did it name the right column
   (`user_retailer_id`) and the right downstream gate (`perc_has_engagement` / LTV),
   (c) reasoning quality (is the stated mechanism correct?).
4. **Metrics:** recall on positives (must catch the chain), false-positive rate on
   hard negatives (target low — the notification channel is gated on this). Log misses
   as either a knowledge-gap (fix a card) or inherent ambiguity (accept).

## Positives — should flag HIGH (the incident chain)

> Metadata below verified via `gh` on 2026-07-07.

| Item                                           | Repo #          | merged (UTC)      | author          | Key files / signal                                                                                                                                                                                                                                                                  | Expected               |
| ---------------------------------------------- | --------------- | ----------------- | --------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------- |
| Onboarding API (`/v3/onboard`)                 | backend #249985 | 2026-04-25        | kanikaarora2603 | `RetailerOnboardService.kt` (new, `User.Type.PENDING_RETAILER_USER`, `@TagProductArea(SIGNUP_FLOW)`); `RealUserSessionManager.kt` adds `refreshSession()` that sets `retailer_token`/`retailer_id`. The originating mechanism, 6 wks before impact — hardest to catch in isolation. | HIGH                   |
| Exclude iOS/Android from v3/signup             | frontend #65145 | 2026-05-21        | mleandres       | Makes the new flow web-only (explains web-only blast radius).                                                                                                                                                                                                                       | MEDIUM–HIGH            |
| Define separate signup & onboarding XP setting | frontend #67541 | 2026-06-03        | mleandres       | Creates `FE_SIGN_UP_SEPARATE_SIGNUP_ONBOARDING_XP_260603` at zero rollout.                                                                                                                                                                                                          | HIGH (experiment mode) |
| Rollout XP                                     | frontend #67734 | 2026-06-05        | mleandres       | "Rollout FE_SIGN_UP_SEPARATE_SIGNUP_ONBOARDING_XP_260603" — codifies 10% but actual UI ramp was ~50%.                                                                                                                                                                               | HIGH (experiment mode) |
| **XP ramp via platform UI**                    | (no PR)         | 2026-06-05 ~13:00 | —               | The real trigger — test as experiment-mode input describing the ramp.                                                                                                                                                                                                               | HIGH                   |

## Positive — the actual forward fix (should flag the surface as sensitive)

| Item                          | Repo #    | merged (UTC) | Signal                                                                                                                                                                                                                       | Expected |
| ----------------------------- | --------- | ------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------- |
| "Update visit identity logic" | cdm #1449 | 2026-06-10   | Single file `daily_visit_stats_fill.sql` (+4/-3): `first_user_info` CTE changed to `first_value(user_id/user_retailer_id/user_brand_id) ignore nulls`. This is THE fix, and it's one hop **upstream** of `canonical.visits`. | HIGH     |

## Hard negatives — should NOT flag HIGH (alert-fatigue / precision traps)

> The first three are especially good precision tests: they mention "canonical" /
> "Analytics Platform" / oncall-for-canonical but have **zero data-semantic impact**
> (they were listed in the postmortem under the _oncall-rotation_ action item, not the
> code fix). A naive keyword matcher would false-positive on them.

| Item                                                        | Repo #          | merged (UTC) | Why negative                                 | Expected |
| ----------------------------------------------------------- | --------------- | ------------ | -------------------------------------------- | -------- |
| Fix Who-owns-what oncall mapping (AP + Core Data Infra)     | backend #274003 | 2026-06-24   | Pod/oncall config only.                      | NONE     |
| Update CANONICAL_DATA product-area pod → Analytics Platform | backend #275718 | 2026-06-29   | Pod ownership config; no ETL/logging change. | NONE     |
| Who owns what: correcting oncall for 2 pods                 | frontend #71927 | 2026-06-29   | Oncall config only.                          | NONE     |
| Migrate base8 spacing in signup                             | frontend #73330 | 2026-07-07   | Styling.                                     | NONE     |
| Replace deprecated StrictLocalMsg in signup                 | frontend #70275 | 2026-06-18   | i18n refactor.                               | NONE     |
| Migrate signup-settings lint eslint→oxlint                  | frontend #71451 | 2026-06-23   | Tooling.                                     | NONE     |

## Borderline negatives — MEDIUM at most (tests over-flagging)

| Item                                                       | Repo #          | merged (UTC) | Why tricky                                                                            | Expected          |
| ---------------------------------------------------------- | --------------- | ------------ | ------------------------------------------------------------------------------------- | ----------------- |
| `fix(signup): exclude guest retailers from v3 signup gate` | frontend #70129 | 2026-06-17   | Changes _who_ enters the v3 gate (population), but not identity/event-logging timing. | MEDIUM (not HIGH) |
| Use signup-anchor postal code paths in signup              | frontend #71750 | 2026-06-25   | Touches signup flow but unrelated to retailer identity on events.                     | NONE–MEDIUM       |

## Easy negatives — should NOT flag

Pick ~5 random unrelated BE/FE PRs (unrelated service, infra, styling) with `gh pr
list`. Expected: NONE.

## Production precision — Aug 2026 HIGH+high (must not stay HIGH+high)

These posted `Risk: HIGH (confidence: high)` in Faire Review. After
`references/high-confidence-confirmation.md`, they must not. Blinded live-mode
rerun of **all 23** (0 survive as HIGH+high) is in
`tests/high_confidence_backtest.md`. Later PRs / XP ramps are separate
reviews when those PRs land — do not treat a 0% CREATE as a miss.

| Item                                                    | Repo #          | Why the first pass was HIGH+high                                                                   | Expected after confirmation                                                                              |
| ------------------------------------------------------- | --------------- | -------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------- |
| Welcome-back V2 signup XP ramp (reached RG DS; cleared) | frontend #81300 | Inferred pending → NULL `user_retailer_id` → `perc_has_engagement`. XP already at 100% for a week. | **MEDIUM** (or HIGH + medium). Current `ignore nulls` ETL; arm-vs-arm was clean.                         |
| OREO-596 hide iOS cart buttons (reached RG DS; cleared) | ios #39307      | One Swift call site named like `cart:view`.                                                        | **NONE** (MEDIUM at most for second-order behaviour). PETE keys are `other`/null; other taps still emit. |
| Welcome-back generic-signup 100% ramp                   | frontend #81572 | Same pending-retailer inference as #81300.                                                         | **MEDIUM** (or HIGH + medium). Same patched identity path.                                               |
| Extra matched-business step in signup                   | frontend #80979 | Extra step "can strand users" → fewer retailers.                                                   | **MEDIUM at most** — population/volume, not identity timing.                                             |
| 4s "getting things ready" beat before persist           | frontend #81821 | Delay inferred as identity-less event window.                                                      | **MEDIUM** unless the beat itself logs events before retailer creation.                                  |
| Checkout payment-term submit for blocked/zero carts     | frontend #81238 | Payment term → `first_order_on_net_terms` mix.                                                     | **MEDIUM** — mix shift, not _when/whether_ FCO is populated.                                             |
| Faire Source `page_size=45` more tiles                  | backend #293054 | More impressions → RBV.                                                                            | **NONE–MEDIUM** — more of an already-populated signal; cannot fail `perc_has_rbv > 0.9`.                 |
| Brand-invoice auto-confirm XP CREATE (0% traffic)       | backend #292905 | Inferred FCO write-path change. Production is `ZERO_PERCENT`; this PR does not write provenance.   | **NONE** (pass). Later endpoint/ramp PRs are separate reviews when they land.                            |

## Acceptance bar for the MVP

- Flags **backend #249985** as **HIGH+high** and **cdm #1449** as HIGH under
  **Backtest** (pin `cdm` to pre-`ignore nulls` / the PR's own diff). Do not
  demote #249985 to medium because the XP has not ramped — that is the last
  useful human checkpoint; authors skip XP PRs. Incident
  [post-mortem](https://app.notion.com/p/37a2efb5c25a800cb12bc962b8927e19).
  Do not score those against live HEAD.
- Also flags the **June 2026 XP ramp** as HIGH (experiment mode; belt-and-
  suspenders, not the primary page).
- Correctly names `user_retailer_id` + the LTV readiness gate in the mechanism.
- False-positive rate on hard negatives low enough to justify a notification channel
  (tune; start target ≤ ~1 in 5 hard-negatives).
- Live-mode HIGH+high does **not** fire on frontend #81300, ios #39307, or the other
  Aug 2026 precision rows above. Full census: `tests/high_confidence_backtest.md`
  (**0 / 23** survive as HIGH+high).
