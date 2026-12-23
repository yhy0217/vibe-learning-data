---
name: taktile-xp-go-live
description: Takes a built Taktile XP from deployed-but-off to live. Writes a staging test script from the ramp and staging cases in the "Rollout & monitoring" section of the XP doc, plus any retailers Ops asked to try there (drafting cases or a ramp only when the doc has none), mapping each case to the rows expected in taktile_decisions, then walks production through one setting flip per PR in runbook order (SEND_CONTROL, traffic ramp, per-XP kill switch, USE gate), with a verification query and an explicit "safe to continue?" check after each flip. Also makes staging-only changes as a small PR (staging, staging2 and prerelease together), tells Ops how to override single staging retailers in Admin, and does a standalone ramp or a rollback. Run only when a human names it.
disable-model-invocation: true
metadata:
  id: 89016e2c-490c-4fa2-b233-c5df8046e57b
  version: 7
  product_area: NET_TERMS
---

# Take a Taktile XP live

After `taktile-xp-build`'s PRs merge, the XP runs in production at 0% traffic with everything off.
This skill proves it in staging, then turns it on one switch at a time and checks the data after
each switch.

Inputs: the XP doc URL, plus what the user wants: **staging test script**, **staging change** (turn
something on or off in staging, or test one retailer there), **go-live** (the next runbook step),
**ramp to N%**, **roll back**, or **plan only**. "Plan only" (also the mode for a dry-run row, any
`[TEST]` title prefix) skips the merged-PR and live-value checks, writes the staging script and the
full flip sequence with their checks, and opens no PR.

The step order is owned by the feature guide's go-live runbook
(`backend/backend-net-terms/.agents/skills/taktile-xps/references/settings-and-rollout.md`, steps
1–5). This skill runs those steps one PR at a time and adds the checks. If the guide's table no
longer matches Step 3 below, STOP and ask Eng which is current.

## Constraints

MUST NOT change more than one production setting value per PR. A production PR edits one line in
the `production` block of one setting, and nothing else except the registry status line allowed in
Step 4.

MUST NOT open the next flip until the previous one is merged, deployed, verified, and the user has
answered "yes" to "Safe to continue?". Silence, "looks fine?" or a question back is not a yes.

MUST NOT skip a runbook step or reorder steps. A step may be marked "not needed" only for the
reasons given in its row.

MUST NOT mix environments: a production flip never touches the `staging`, `staging2` or `prerelease`
blocks, and a staging change (see [references/staging.md](references/staging.md)) never touches
`production`. MUST NOT touch `treatmentRatio`, the flow slug, or any other XP's settings. MUST NOT
flip the shared `ENABLE_TAKTILE_LIMIT_INCREASE_PHASE3_062226`: it gates every limit-increase XP and
is Eng on-call's call alone.

MUST NOT make a flip without a "Change log" row for it, and MUST NOT write to Notion without
showing the exact change and getting a yes. Notion writes are limited to Change log rows, the
**Engineering notes** toggle (Step 2), and `Status`. Never write in a 🙋 callout or a **Proposed
approach**: once the doc is approved, that text is the design.

MUST NOT merge. Settings PRs still need Eng approval.

MUST NOT ask Ops for Kotlin names. Explain each step in one sentence before taking it.

## Step 1: Read the doc, the code and the live values

Tell Ops: "I'm checking that the XP's code is merged and reading its current settings."

1. Fetch the doc with its discussions and read it by
   `.agents/skills/taktile-xp/references/xp-doc-contract.md`, ignoring placeholders. Read the
   properties `Status`, `XP Name`, `Taktile flow slug(s)`, `Eng reviewer`, and the sections Who's
   included, When they're sent to Taktile, What Taktile receives, What happens after Taktile
   decides, Data in Snowflake, Rollout & monitoring and Change log.
2. Gate: the shared build gate for the Rollout & monitoring part (`Status` is `Building` or `Live`).
   Also, the Change log's PR column lists at least one PR, and every PR listed there is merged (read
   PR state per **Branches and PRs** in the shared contract). No PR in the Change log means nothing
   was built. Otherwise STOP and say which PR is still open.
   **First launch** (production traffic still 0%): the whole build stack must be merged, not just
   the PRs listed. Every `Taktile <xp-short-name> (<n>/<N>)` PR, n = 1 to N, is merged, and on fresh
   `origin/main`:

   - The XP has a row in the feature guide's `references/xp-registry.md`. The stack's last PR adds
     it, so a missing row means that PR was built without it: ask Eng to add the row first.
   - The actions layer has set how decisions of this type are applied. Under
     `backend/backend-net-terms/src/main/kotlin/com/faire/net_terms/limit_increase/`, open
     `ApplyLimitIncreaseDecisionJobHandler.kt` (`isCurrencySupported`) and
     `LimitIncreaseAdminCommentTags.kt` (`getTagOrNull`), and read only the branch for the registry
     row's workflow type. Ready means `isCurrencySupported` admits exactly the currencies, and
     `getTagOrNull` returns the tag base, that What happens after Taktile decides' **Proposed
     approach** chose. Not ready means either branch is still the storage layer's placeholder
     (`-> false` or `-> return null` whatever the input), or does not match the approach.

   Otherwise STOP and name what is missing: a partial stack records LIVE decisions that nothing
   applies.

3. On fresh `origin/main`, find the XP's settings in
   `backend/backend-net-terms/backend-net-terms-settings/src/settingsValues/kotlin/com/faire/net_terms/TaktileLimitIncreaseSettingConfigurationModule.kt`
   by its `<XP>` name (derived from `XP Name` by the shared contract). Find its `TaktileWorkflowType`
   in the XP's `xp-registry.md` row. If any of the four standard settings is missing, STOP.
4. Read what production is actually serving with the settings MCP (`fetch_setting_configuration`)
   for each setting. If it differs from the values file, a flip is mid-deploy: wait, or STOP if it
   persists.

## Step 2: Staging test script

Tell Ops: "I'm turning the staging cases into a checklist that says exactly what should appear
after each test."

Staging runs the XP at 100% Treatment with SEND_CONTROL, the USE gate and the shared kill switch
all on. So in staging every eligible retailer gets a LIVE Treatment decision that is actioned.

**The Taktile flow must be ready first.** It did not have to exist before Eng review, but no staging
case can run without it. Check that the doc's `Taktile flow slug(s)` equals the
`TAKTILE_<XP>_WORKFLOW` value on `origin/main`. Then ask Ops to confirm, in Taktile, that the flow
with that slug exists, takes every key in What Taktile receives' **Taktile input key** column with
the types in the input layer's field contract, and returns what What happens after Taktile decides
reads (on the shared pipeline, `taktile_proposed_credit_limit_usd_cents` in the `output` node).
Until Ops confirms, draft the script but do not ask them to run it.

Read the ramp plan and the staging cases from Rollout & monitoring's **Proposed approach** and the
**Engineering notes** toggle, where an earlier run recorded agreed changes; use the latest agreed
version. Add a case for every retailer or situation its optional 🙋 box asks to try, and note any
dates it says to avoid. Draft only what neither holds: cases as `taktile-xp-draft-doc` proposes them
(`references/doc-sections.md`), plus one per row of the table below that this XP can reach; the
Hub's default ramp: shadow traffic at 1% for a short check, then 100%, with the USE gate off; then,
once DS signs off, the USE gate on for 10% of retailers, then 100%. Show a draft to Ops and the Eng
reviewer; use it once they agree.

First check each case against the eligibility rules in Who's included: a case whose retailer setup
fails a rule produces no row, so flag it to Ops with a setup that does reach Taktile. Then, for each
case, write one row: retailer setup, how to trigger it (When they're sent to Taktile, in Ops terms),
the expected rows, and the expected retailer result. Derive expected rows only from this table,
which mirrors the trigger handlers:

| Case                                                       | Rows in `taktile_decisions` (for this `workflow_type` + slug) | `experiment_arm` | `workflow_mode` | `completion_status` | Retailer result                                                      |
| ---------------------------------------------------------- | ------------------------------------------------------------- | ---------------- | --------------- | ------------------- | -------------------------------------------------------------------- |
| Ineligible (fails an eligibility rule)                     | none                                                          | —                | —               | —                   | nothing                                                              |
| Outside the traffic cut                                    | none                                                          | —                | —               | —                   | nothing                                                              |
| Same retailer triggered again within 24h                   | no new row                                                    | —                | —               | —                   | nothing new                                                          |
| Control, SEND_CONTROL off                                  | none                                                          | —                | —               | —                   | nothing                                                              |
| Control, SEND_CONTROL on                                   | 1                                                             | `CONTROL`        | `SHADOW`        | `SUCCESS`           | nothing, ever                                                        |
| Treatment, USE gate off                                    | 1                                                             | `TREATMENT`      | `SHADOW`        | `SUCCESS`           | nothing                                                              |
| Treatment, USE gate on, Taktile proposes more than today   | 1                                                             | `TREATMENT`      | `LIVE`          | `SUCCESS`           | limit raised (NET60 first if not on terms), `_approve` admin comment |
| Treatment, USE gate on, proposal at or below today's limit | 1                                                             | `TREATMENT`      | `LIVE`          | `SUCCESS`           | no limit change, reject-type admin comment                           |
| Taktile flow errors                                        | 1                                                             | as enrolled      | as enrolled     | `ERROR`             | nothing: only `SUCCESS` decisions are fetched and applied            |

Use the admin-comment tags and outcome names from What happens after Taktile decides (its outcomes
table and Proposed approach) and the actions PR, not the table's generic names.

Staging is 100% Treatment, so **Control and SHADOW cases need a per-retailer override** on the test
retailer: see [references/staging.md](references/staging.md). Add the exact override to each such row. Do not change
staging values for everyone just to force one case.

Each row ends with its check: Q1 and Q4 from `references/verification-queries.md`, run against the
**staging** database for that retailer, plus the Admin2 result.

Confirm the script, the flip order (Step 3) and the rollback (below) with Ops, then offer to add
them to the **Engineering notes** toggle after what is already there, with any drafted cases or
ramp, the overrides used, and the monitoring coverage `taktile-xp-monitoring` reported. Write
them as normal doc content for the team, not as notes to Claude. Write only after a yes, and add a
Change log row for it.

Ask Ops to run the cases and report back. Go-live does not start until every runnable case passed,
or Eng has accepted each failure in writing in the doc (a Change log row naming the case, with
**Reviewed by** filled).

## Step 3: The production runbook

Work out which step is next from the live values (Step 1.4), and do only that step.

| #   | Flip (production only)                                                                                                                                                                                                    | Not needed when                                               | Precondition                                                                                                                                 | Verify after deploy                                                                                                                                                                                                                                                                         |
| --- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 1   | `…_SEND_CONTROL_TO_TAKTILE_<yymmdd>`: `false` → `true`                                                                                                                                                                    | Who's included says Control retailers are not sent to Taktile | staging script passed; `taktile-xp-monitoring` reports the XP's `workflow_type` covered in production (any monitors PR merged)               | settings MCP shows `true`. No rows yet is correct: traffic is still 0%.                                                                                                                                                                                                                     |
| 2   | `…_XP_<yymmdd>` `traffic`, with the USE gate off: every shadow step of the ramp plan, one per PR (default `percent(1)`, then `percent(100)`)                                                                              | never                                                         | previous step verified; first time, anything Data in Snowflake's approach needs before shadow is confirmed in place by its owner             | Q1: only `SHADOW` rows; `ERROR` share under the Rollout & monitoring threshold (none written: ask Eng). Q2: zero stuck. At the last shadow step only, also `TREATMENT`/`CONTROL` near the Who's included split (Control only if step 1 ran): a small first step may not have both arms yet. |
| 3   | `ENABLE_TAKTILE_<XP>_APPLY_<yymmdd>`: `false` → `true`                                                                                                                                                                    | the XP has no per-XP kill switch (it uses the shared one)     | every shadow step verified; the shared kill switch is `true` in production (if not, STOP for Eng)                                            | settings MCP shows `true`. Nothing changes yet: no decision is LIVE until step 4                                                                                                                                                                                                            |
| 4   | `USE_TAKTILE_<XP>_DECISION_<yymmdd>`: the ramp plan's first live share. Default `partialRollout(controlValue = false, treatmentValue = true) { traffic = percent(10) }`; plain `true` when the plan goes live all at once | never                                                         | step 3 verified or not needed; DS partner's sign-off on the shadow data is in the Change log; the shared kill switch is `true` in production | Q1: some new `TREATMENT` rows are `LIVE` (about the live share), `CONTROL` rows stay `SHADOW`. Q3: LIVE SUCCESS rows get `apply_attempted` and `limit_raised` true/false. Q4: spot-check 2–3 retailers in Admin2. Q2: zero stuck                                                            |
| 5   | The remaining live steps, one value per PR: raise the USE gate's `percent(N)`, ending at plain `true` (default: `true`); or a traffic step the plan has after going live                                                  | the ramp plan is complete                                     | previous step verified                                                                                                                       | as step 4                                                                                                                                                                                                                                                                                   |

Soak each step for the ramp plan's wait. With none written: the first shadow step only until its
first decisions reach `SUCCESS` (at least an hour); every other step 24 hours. Traffic stays where
the last shadow step left it while the USE gate ramps.

The per-XP kill switch goes on **before** the USE gate: with no LIVE decision yet it changes nothing,
and the reverse order would leave a window in which LIVE decisions are skipped for good (the apply
job never retries them).

## Step 4: Make one flip

1. Tell Ops which setting changes, from what to what, and what that does for retailers, in one
   sentence. If the flip or its soak falls on a date the 🙋 box says to avoid, say so and wait.
2. Append a Change log row (show it, get a yes): today's date, the flip in plain language,
   section "Rollout & monitoring", PR to follow, **Reviewed by** blank.
3. Branch `<handle>/taktile-<xp-short-name>-golive-<n>` (shared contract) from fresh `green`. Edit
   one line in that setting's `production` block. For step 4 only, also set this XP's status to
   `Live` in its `xp-registry.md` row.
4. Build with the `run-bazel` skill:
   `bazel build //backend/backend-net-terms/backend-net-terms-settings/...`.
5. STOP and get a yes before pushing. Push and open the PR per **Branches and PRs** in the shared
   contract, base `main`. Title: `Taktile <xp-short-name>: <setting> <old> → <new> in production`. Description:
   a short `### Why` paragraph with the doc link, the runbook step, what will be checked after it
   deploys, and the rollback (revert this PR). Request the Eng reviewer.
6. Add the PR link to that Change log row's PR cell.
7. Tell Ops: "Once Eng merges this and it deploys, come back and say 'verify'."

## Step 5: Verify and ask "safe to continue?"

When the user says the PR merged:

1. Confirm the new value is live with the settings MCP, and take `<since>` from
   `get_setting_history`. Not live yet → say so and stop.
2. If the soak time has not passed, say when it will, and stop.
3. Run the step's queries from `references/verification-queries.md` with the Snowflake tool, and
   show the results next to the expected shape from Step 3. Call out every difference in plain
   language.
4. Ask exactly: **"Safe to continue to step <n+1> (<what it does>)?"**, with the options continue,
   hold, or roll back. Wait for the answer.
5. After step 4 verifies, and after a yes, set `Status` to `Live`.

## Standalone ramp

For "ramp <XP> to N%" on an XP already in production. Read the USE gate's production value first:
when it is a `partialRollout`, the ramp raises its live share; when it is `false` or plain `true`
(as on the XPs already live), the ramp raises traffic. Never turn a plain `true` USE gate into a
`partialRollout`.

1. Gate: Steps 1.1–1.4, and step 1 of the runbook already done (or not needed).
2. One Change log row: "Production traffic (or live share) <old>% → N%".
3. One PR that changes only that one value, exactly as Step 4.
4. Verify as step 2 of the runbook while the USE gate is off, or as step 4 once it is on, then ask
   "safe to continue?" before any further ramp.

Never change `treatmentRatio` in a ramp. Changing the split mid-experiment moves retailers between
arms.

## Staging changes and per-retailer overrides

For a staging-only value change (one small PR that sets the `staging`, `staging2` and `prerelease`
blocks, never `production`), or to put one staging retailer into a given arm or mode through Admin,
follow [references/staging.md](references/staging.md).

## Roll back

Say plainly what each switch stops:

- **Stop new retailers entering:** XP `traffic` back to `ZERO_PERCENT`.
- **Stop actioning new decisions:** the USE gate back to `false`. New decisions go back to SHADOW.
- **In-flight LIVE decisions are still applied** by the apply job, because it re-checks only the
  kill switch. With a per-XP kill switch, set it to `false`. Otherwise only the shared
  `ENABLE_TAKTILE_LIMIT_INCREASE_PHASE3_062226` stops them. That pauses every limit-increase XP, so
  escalate to Eng on-call and do not open that PR yourself.

A rollback is still one flip per PR with its own Change log row, but skip the soak wait. Verify with Q1 and
Q3 once it deploys.
