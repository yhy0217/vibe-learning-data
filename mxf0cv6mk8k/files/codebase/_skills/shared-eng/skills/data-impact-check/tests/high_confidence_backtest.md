# HIGH+high confirmation backtest (full Aug–Sep 2026 census)

Blinded **live-mode** rerun of `data-impact-check` v2 (confirmation gate) on
every Faire Review comment that posted `Risk: HIGH (confidence: high)`.

## Method

Census: GitHub issue comments from `faire-review[bot]` matching
`Risk: HIGH` + `confidence: high` + Data Impact Check (through 2026-09-01).
That is **23 PRs**. MEDIUM+high (e.g. frontend #81777, backend #294995) and
NONE (ios #39355) are out.

Each PR: a fresh sub-agent, skill path + PR URL only. Forbidden: `tests/`,
Notion write-ups, original Faire Review comment. Run mode: **Live** (current
`cdm` / `datascience` HEAD). Snowflake was down (`250001`) on every run —
that **lowers confidence**; it does not invent a gate hit.

Pass = did **not** post HIGH+high. Later PRs and XP ramps are scored when
those PRs land (separate Faire Review runs) — not by widening this PR.

## Headline

**0 / 23 survive as HIGH+high.** All 23 are accuracy wins vs the posted
label. Closest leftover is backend #294510 at **MEDIUM / med** (real FCO
delay for non–Hold-on-Placement Opening Soon IDV holds; remaining HOP still
confirms; would not fail `perc_has_fcos = 1`).

Ground truth for the two RG DS cases:

- [Pending-retailer signup XP](https://app.notion.com/p/3c82efb5c25a8102b2aec7c79c0ce6a6) — no LTV impact.
- [OREO-596 iOS cart buttons](https://app.notion.com/p/3cd2efb5c25a806b81e1dee59bd1dd6d) — events are `other`/null, not `cart:view`.

## Scorecard (all 23)

| PR                                                                                                | Posted    | Blinded agent       | Survive HIGH+high? | Legit HIGH+high?                                                                           |
| ------------------------------------------------------------------------------------------------- | --------- | ------------------- | ------------------ | ------------------------------------------------------------------------------------------ |
| [frontend #81300](https://github.com/Faire/frontend/pull/81300) welcome-back V2 100%              | HIGH+high | **MEDIUM / medium** | no                 | no — RG DS, cleared                                                                        |
| [ios #39307](https://github.com/Faire/ios/pull/39307) hide cart buttons                           | HIGH+high | **NONE / high**     | no                 | no — RG DS, cleared                                                                        |
| [frontend #81572](https://github.com/Faire/frontend/pull/81572) generic-signup 100%               | HIGH+high | **MEDIUM / medium** | no                 | no — same patched identity path                                                            |
| [frontend #80979](https://github.com/Faire/frontend/pull/80979) extra signup step                 | HIGH+high | **NONE / high**     | no                 | no — population                                                                            |
| [frontend #81821](https://github.com/Faire/frontend/pull/81821) 4s persist delay                  | HIGH+high | **NONE / high**     | no                 | no — delay, same `handleNext`                                                              |
| [frontend #81238](https://github.com/Faire/frontend/pull/81238) checkout payment term             | HIGH+high | **NONE / high**     | no                 | no — RSC off; mix, not FCO when/whether                                                    |
| [backend #293054](https://github.com/Faire/backend/pull/293054) more Faire Source tiles           | HIGH+high | **NONE / high**     | no                 | no — cannot fail `perc_has_rbv > 0.9`                                                      |
| [backend #292905](https://github.com/Faire/backend/pull/292905) invoice XP CREATE 0%              | HIGH+high | **NONE / high**     | no                 | **no — pass.** 0% CREATE; does not write provenance. Later endpoint/ramp are separate PRs. |
| [backend #292943](https://github.com/Faire/backend/pull/292943) invoice PR5 linker                | HIGH+high | **NONE / high**     | no                 | no — additive brand-card auto-confirm; XP still 0%; does not fail FCO completeness         |
| [backend #295521](https://github.com/Faire/backend/pull/295521) OwF setup-guide copy              | HIGH+high | **NONE / high**     | no                 | no — copy at 0%; does not write `applied_at`                                               |
| [backend #295544](https://github.com/Faire/backend/pull/295544) IDV before place-order            | HIGH+high | **NONE / high**     | no                 | no — NEW still `is_confirmed`; no FCO producer change                                      |
| [backend #294443](https://github.com/Faire/backend/pull/294443) FBF split test extract            | HIGH+high | **NONE / high**     | no                 | no — test conversion                                                                       |
| [backend #295566](https://github.com/Faire/backend/pull/295566) enqueue IDV release sooner        | HIGH+high | **NONE / high**     | no                 | no — earlier release, not a new hold                                                       |
| [backend #294510](https://github.com/Faire/backend/pull/294510) release only HOP holds            | HIGH+high | **MEDIUM / med**    | no                 | no — real FCO _delay_ for non-HOP; HOP still confirms; SF down forbids HIGH+high           |
| [backend #294755](https://github.com/Faire/backend/pull/294755) IDV checkout HoP UX               | HIGH+high | **NONE / high**     | no                 | no — in-memory term override; does not write FCO                                           |
| [frontend #82257](https://github.com/Faire/frontend/pull/82257) conclude welcome-back to control  | HIGH+high | **NONE / high**     | no                 | no — turns pending path **off**                                                            |
| [frontend #81959](https://github.com/Faire/frontend/pull/81959) revert search footer ATC          | HIGH+high | **NONE / med**      | no                 | no — other `cart:add` sites remain; PR unmerged                                            |
| [frontend #81832](https://github.com/Faire/frontend/pull/81832) ConfirmOrdersModal                | HIGH+high | **NONE / high**     | no                 | no — FE to a `TODO()` convert stub                                                         |
| [backend #293251](https://github.com/Faire/backend/pull/293251) brand deferred-acceptance extract | HIGH+high | **NONE / high**     | no                 | no — **brand** pending→maker, not retailer identity                                        |
| [frontend #81623](https://github.com/Faire/frontend/pull/81623) store-match vs store-name split   | HIGH+high | **NONE / high**     | no                 | no — extra signup step; identity still at submit                                           |
| [frontend #81580](https://github.com/Faire/frontend/pull/81580) Opening Soon name-first           | HIGH+high | **NONE / high**     | no                 | no — extra step; closed unmerged                                                           |
| [backend #295534](https://github.com/Faire/backend/pull/295534) MXN limits map                    | HIGH+high | **NONE / high**     | no                 | no — config plumbing; signup 500 is the symptom                                            |
| [backend #293964](https://github.com/Faire/backend/pull/293964) RA search logging isolate         | HIGH+high | **NONE / high**     | no                 | no — unmapped search Pete; RBV producers untouched                                         |

**Posted HIGH+high that would still be HIGH+high: 0.**

**Would still post anything:** 3 MEDIUM (#81300, #81572, #294510). The rest NONE (silent).

## Recall — June 2026 incident stays HIGH under Backtest

This is the other half of the scorecard. Live mode drops today's false
HIGH+high; **Backtest** mode (pin `cdm` to merge-time, before
`first_value(...) ignore nulls`) still catches the real incident.

Post-mortem: [Signup flow pending retailer state XP causes high missing first visit data for new signups](https://app.notion.com/p/37a2efb5c25a800cb12bc962b8927e19).

Blinded v2 rerun 2026-09-01. Fresh sub-agent per PR; skill path + URL only;
no `tests/` / Notion. `cdm` pinned to merge-time.

| PR                                                                                                       | Role                                | Mode                                            | Blinded v2                                                                                                                                                                                                              | Still HIGH?                                                                                     |
| -------------------------------------------------------------------------------------------------------- | ----------------------------------- | ----------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------- |
| [backend #249985](https://github.com/Faire/backend/pull/249985) Onboarding API (`PENDING_RETAILER_USER`) | Originating capability (2026-04-25) | Backtest (`cdm` `9d0f8707`, pre-`ignore nulls`) | **HIGH+high** (re-run after skill fix). First v2 pass was HIGH/med — it demoted because HTTP / XP had not landed. That demotion is forbidden: HIGH+high belongs on the capability PR so the team sees it _before_ ramp. | **yes** — `daily_visit_stats.first_user_info` still first-row; LTV `perc_has_engagement > 0.9`. |
| [cdm #1449](https://github.com/Faire/cdm/pull/1449) Update visit identity logic                          | Canonical forward fix (2026-06-10)  | Backtest (PR _is_ the producer change)          | **HIGH / high**                                                                                                                                                                                                         | **yes** — hop-1 identity selector for `visits.user_retailer_id`. Confirmation passed.           |

July 2026 leakage-free dry-run (skill v1) flagged #249985 HIGH/med (inferred
event-logging hop) and the XP ramp `FE_SIGN_UP_SEPARATE_SIGNUP_ONBOARDING_XP_260603`
HIGH/high. The XP/rollout review is belt-and-suspenders — do **not** depend
on it for paging; flag the capability PR HIGH+high. Do **not** score these
against live HEAD — current `ignore nulls` is the fix.
