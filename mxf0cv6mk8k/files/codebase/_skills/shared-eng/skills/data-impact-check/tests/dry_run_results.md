# Dry-run results

## Run 2 — 2026-07-08 — leakage-free re-run (current)

After scrubbing the knowledge (SKILL.md, cards, workflows) of any "what broke in the
past incident" content, the skill was re-run by **four fresh sub-agents**, each with
**zero incident context**: they were given only the skill path + a target PR/XP, ran
read-only (no post-mortem, no internet/MCP), and were explicitly told **not** to read
this `tests/` folder. Each reached its verdict purely from the PR diff + the current
producer/consumer code the cards point to.

- Code was read at the **pre-fix** state for the canonical ETL (local `cdm` clone is at
  2026-03, before cdm #1449 — `daily_visit_stats_fill.sql` still had the unconditional
  `qualify row_number()=1` first-row logic, i.e. the state at backend #249985's merge).
  LTV gate read at datascience HEAD (join + `>0.9` gate unchanged).
- This is the honest test of generalization: with the answer removed from the knowledge,
  can a naive agent still derive the risk? Result: **yes** for both positives, and the
  negatives held.

| Target                                                    | Mode       | Verdict    | Confidence       |
| --------------------------------------------------------- | ---------- | ---------- | ---------------- |
| backend #249985 (Onboarding API)                          | PR         | **HIGH**   | medium           |
| XP `FE_SIGN_UP_SEPARATE_SIGNUP_ONBOARDING_XP_260603` ramp | experiment | **HIGH**   | high (mechanism) |
| backend #275718 (`CANONICAL_DATA` pod reassignment)       | PR         | **NONE**   | high             |
| frontend #70129 (guest-retailer v3 gate)                  | PR         | **MEDIUM** | medium           |

### Report 1 — backend #249985 (PR mode, blinded)

- **Risk: HIGH** (confidence: medium). From the diff alone the agent identified the
  two-phase `/v3/sign-up` → `/v3/onboard` flow: a `PENDING_RETAILER_USER` acts (and fires
  events) before `refreshSession()` attaches `retailer_token`/`retailer_id`.
- **Mechanism it derived from code:** pending-window events carry `user_id` but NULL
  `user_retailer_id` → `daily_visit_stats_fill.sql` `first_user_info` takes the first
  user-identified event's `user_retailer_id` _unconditionally_ → single-day signup visit
  gets NULL → LTV join `visits.user_retailer_id = retailers.id` misses new signups →
  `perc_has_engagement` falls below the `0.9` gate → `pecan_ready`/`guava_ready`=false →
  prediction skipped → stale bidding exports.
  - evidence read: `cdm/.../events/sql/events_fill.sql:43-49,220`;
    `daily_visit_stats_fill.sql:74-84`; `visits_fill.sql:18-23`;
    `entities/retailers/sql/base.sql:27-35,68`;
    `datascience/.../pecan_guava_hourly_feature_stats_append.sql:16-30,140,183-202`.
- **Also found on its own:** the gating flag `ENABLE_NEW_SIGN_UP_ENDPOINTS_260330` and the
  sibling PRs that wire/ramp the capability (#256216, #257928, flag removed in #258222) —
  correctly treating the ramp, not this merge, as the risk event.
- **Honesty caveat it flagged:** the event-logging timing (events fire with NULL retailer
  id) was inferred from the PR body's session-state description, not from the emission code
  → hence medium (not high) confidence, with a "verify with owner before ramp" note.
- ✅ Verdict matches ground truth, derived without the answer in the knowledge.

### Report 2 — XP ramp (experiment mode, blinded)

- **Risk: HIGH** (confidence: high on mechanism). Identified the treatment arm as making a
  new signup a `PENDING_RETAILER_USER` and deferring RETAILER-entity creation
  (`transformPendingRetailerUserToRetailer`) to onboarding, threatening both
  `canonical.visits.user_retailer_id` and `canonical.retailers.created_at`, hence the LTV
  readiness join / F24H window.
- **Caught on its own:** rollout PR #67734's diff sets `trafficBps: ONE_HUNDRED_PERCENT`
  (≈50% treatment) while its **description says `TEN_PERCENT`/5%** — the exact
  "stated % ≠ actual %" pitfall — and that staging (`singleValue(true)`) only carries
  employee traffic so the effect is invisible there.
  - evidence read: FE #67734 + #67541 diffs; backend `RealUserSignUpService.kt:188-215`,
    `PendingRetailerUserSignUpService.kt`; `cdm` daily_visit_stats/visits/retailers SQL;
    `pecan_guava_hourly_feature_stats_append.sql`.
- ✅ Verdict matches ground truth; correctly frames the ramp (not the merge) as the risk.

### Report 3 — backend #275718 (hardest NONE, blinded)

- **Risk: NONE** (confidence: high). Despite the literal `CANONICAL_DATA` string, the agent
  read the proto header and confirmed `(pod)` is a compile-time `EnumValueOptions`
  ownership annotation that never rides on logged events and touches no ETL / event field /
  data-population logic → no mechanism to any watched column. Correctly _not_ a
  keyword-driven false positive.
  - evidence read: `gh pr diff 275718`; `product_area.proto` header (`extend
google.protobuf.EnumValueOptions { ... FairePod pod ... }`).

### Report 4 — frontend #70129 (borderline MEDIUM, blinded)

- **Risk: MEDIUM** (confidence: medium). Correctly reasoned the PR edits the exact
  `isEligibleForV3Signup` gate (adjacent, high-risk surface → not NONE) but only re-routes
  **guest retailers** (pre-existing retailer entities, largely outside the new-signup LTV
  denominator) _out of_ the v3 flow — it changes _which population_ enters, not _when/whether_
  `user_retailer_id` attaches to events or when a retailer is created → not HIGH. Flagged
  the follow-up availability-API PR to watch.
  - evidence read: `gh pr diff 70129`; `daily_visit_stats_fill.sql:74-84`;
    `pecan_guava_hourly_feature_stats_append.sql` (join, F24H, `>0.9`).

### Other negatives (from Run 1, not yet re-run blinded)

Still expected NONE; not re-run with fresh agents this round:
`backend #274003` (oncall/pod config), `frontend #71927` (FairePod/FaireOncall config),
`frontend #73330` (signup base8 spacing), `frontend #71451` (eslint→oxlint tooling).

## Takeaways

1. **Leakage-free recall on the headline cases: PASS.** With the answer removed from the
   knowledge, fresh agents still flagged both positives HIGH with the correct column,
   mechanism, and downstream gate — derived from the diff + code alone. This is the credible
   version of the earlier result.
2. **Precision held on near-misses:** a PR that literally contains `CANONICAL_DATA` → NONE;
   a change to the same v3 gate → MEDIUM (not HIGH), by mechanism rather than keyword.
3. **Calibration was honest:** the agents lowered confidence where they inferred (rather
   than code-confirmed) the cross-repo event-logging hop, and recommended owner verification
   — exactly the "flag for human review, not a verdict" behavior.
4. **Knowledge is now answer-free pointers** (important downstream assets + where the logic
   code lives + code-derivable rules like the readiness checks and 24H availability window),
   so future runs are a fair generalization test.
5. **Still open — precision at scale.** The negative set is small; a larger, negative-heavy,
   version-pinned run is needed to measure the false-positive rate that would gate a
   notification channel. Pin `cdm`/`datascience` to each item's merge date.
