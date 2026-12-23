# Staging changes and per-retailer overrides

Part of `taktile-xp-go-live`. The shared contract is `.agents/skills/taktile-xp/references/xp-doc-contract.md`.

## Staging changes

For "turn <XP> on/off in staging", "send Control to Taktile in staging", or any other staging-only
value change. Staging values ship through a normal settings PR, so the aim is a small PR the Eng
reviewer can approve in minutes. No soak and no production check is needed.

1. Gate: go-live's Steps 1.1–1.3. The setting must already exist on `origin/main`; if the XP's settings PR has
   not merged, say so and stop.
2. Tell Ops which setting changes, from what to what, and what that does in staging, in one
   sentence. A request that touches several of this XP's settings can go in one PR.
3. Append a Change log row (show it, get a yes): today's date, "Staging: <change>", section
   "Rollout & monitoring", PR to follow, **Reviewed by** blank.
4. Branch `<handle>/taktile-<xp-short-name>-staging-<n>` from fresh `green`. For each setting, set
   its `staging`, `staging2` and `prerelease` blocks to the same new value. Add a missing
   `staging2` or `prerelease` block rather than leaving it to inherit: `prerelease` falls back to
   **production**, so a staging-only change without it does nothing there. Never edit `production`.
5. Build with the `run-bazel` skill: `bazel build //backend/backend-net-terms/backend-net-terms-settings/...`.
6. Get a yes, then push and open the PR per **Branches and PRs** in the shared contract, base `main`.
   Title: `Taktile <xp-short-name>: <setting> → <value> in staging`. Description: a short
   `### Why` paragraph with the doc link and what Ops will test. Request the doc's `Eng reviewer`.
7. Add the PR link to the Change log row, and tell Ops: "Once this merges and deploys, staging will
   have the new value. That's usually a few minutes after merge."

To change the value for **one retailer** in staging without a PR, see **Per-retailer overrides** below.

## Per-retailer overrides

Ops can put a single staging retailer into a given arm or mode themselves, with no PR. Claude cannot
do this for them: it is done in Admin, under the person's own access. Claude's job is to say exactly
what to set. Faire Finder (Admin's AI search) cannot apply overrides either. In staging it can create
test accounts, which is useful for making the test retailer.

**Where:** staging Admin2 → **Setting Override** (`/admin2/setting-override`). It needs the ADMIN role
and the `UPDATE_SETTING_OVERRIDE` capability; staging Risk Ops Underwriting has both. Enter the
setting name, the bucket and the retailer token (`r_…`). A bulk CSV (`query_setting,bucket,identifier`)
does many retailers at once, and a blank bucket removes an override.

| Setting                                                     | Buckets                                 | Effect                                                                    |
| ----------------------------------------------------------- | --------------------------------------- | ------------------------------------------------------------------------- |
| XP arm, `TAKTILE_<XP>_XP_<yymmdd>`                          | `treatment`, `control`                  | Puts the retailer in that arm and enrols it whatever the traffic cut      |
| USE gate, `USE_TAKTILE_<XP>_DECISION_<yymmdd>`              | `override-enabled`, `override-disabled` | For a Treatment retailer, LIVE (actioned) or SHADOW (recorded only)       |
| Per-XP kill switch, if the XP has one                       | `override-enabled`, `override-disabled` | Lets or stops the apply step for that retailer                            |
| SEND_CONTROL, the flow slug, any other non-retailer setting | none                                    | Cannot be overridden per retailer. Use **Staging changes** (a PR) instead |

The decision is LIVE only when the retailer is in `treatment` **and** the USE gate is on. A
`control` retailer is always SHADOW, whatever its USE override, so never pair `control` with
`override-enabled` to test a LIVE case.

If a gate's staging value is a plain `singleValue` (XPs built before these skills), the override is
silently ignored. Offer a **staging change** PR that gives it the two `testSegment`s from
`taktile-xp-settings`, and wait for it to deploy first.

Things to tell Ops each time:

- **Set the override before the retailer is sent to Taktile.** A sign-up trigger fires within
  moments of sign-up, before a new retailer's token exists to override. Use an existing test retailer
  on a trigger that can be re-run, or test the first pass on the staging defaults. The same retailer
  is not sent again within 24 hours.
- **Overrides are per environment.** One set in staging does not apply in staging2 or prerelease.
- **Allow a few minutes to take effect**, and confirm with Q1 from `references/verification-queries.md`
  (the row's `experiment_arm` and `workflow_mode`) before trusting the result.
- **Remove overrides after testing** (blank bucket, or the CSV), so later tests start clean.
- Staging records no experiment assignment for these XPs, so don't use assignment events to check
  an override.

Write the overrides used for each test case into the **Engineering notes** toggle with the staging
script (go-live Step 2), so the next tester can repeat them. Never edit a **Proposed approach**.
