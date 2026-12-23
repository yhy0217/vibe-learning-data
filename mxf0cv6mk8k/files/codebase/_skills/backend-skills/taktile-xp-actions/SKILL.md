---
name: taktile-xp-actions
description: Wire the outcomes of an approved limit-increase-shaped Taktile XP to the actions that already exist in ApplyLimitIncreaseDecisionJobHandler (raise the net-terms limit, move to NET60 first if not on terms, admin comment). Changes are limited to a closed list - the admin-comment tag, the isCurrencySupported branch, the decision mapping, an extra output field, comment text, and new guards such as a max-limit cap (none exists today) or a per-XP kill switch. Also edits a live XP's mappings, such as a new rejection reason or new comment text. Stops and hands off to taktile-xp-request-new-action when an outcome needs an action that does not exist. Manual invocation only - run it only when a human names it, or when taktile-xp-build calls it for layer 7 of the stack.
disable-model-invocation: true
metadata:
  id: c7c1e008-84b3-4051-a8dd-2ac0f4a6ffd8
  version: 6
  product_area: NET_TERMS
---

# Taktile XP — actions

The audience is UW Ops, who are semi-technical. Before each step, explain in one sentence what it
does and why. Ask business questions only; derive Kotlin from the code.

Read first:

- the feature-guide catalog `backend/backend-net-terms/.agents/skills/taktile-xps/references/actions-and-outputs.md`:
  what the apply step does today, which decisions never reach it, and which guards exist
- `backend/backend-net-terms/src/main/kotlin/com/faire/net_terms/limit_increase/ApplyLimitIncreaseDecisionJobHandler.kt`,
  the source of truth for the apply behaviour (the LI Eng Spec has no apply design)

Where the catalog and the code disagree, the code wins. Fix the catalog in the same PR and say so.

## Constraints

Run only when a human names this skill, or when `taktile-xp-build` hands this layer to it.

MUST NOT start until the build gate in `.agents/skills/taktile-xp/references/xp-doc-contract.md`
passes for the **What happens after Taktile decides** part (and **Rollout & monitoring**, when its
approach includes a per-XP kill switch).

MUST NOT choose a design on Eng's behalf. For a 🔴 outcome, build only what the approved **Proposed
approach** of **What happens after Taktile decides** says, within the change list. A design question
it leaves open (what happens to a retailer for an outcome) is a STOP: ask Ops and Eng to settle it
in the doc (a comment or an edit). Implementation details it leaves open are yours: follow the
nearest existing XP's actions, and explain the choice in the PR description.

MUST NOT add a new action type. If an outcome needs anything outside "raise the limit (moving to
NET60 first if not on terms)" and "write an admin comment", STOP and offer
`taktile-xp-request-new-action`.

MUST NOT change the apply gates: Phase 3 kill switch, `SUCCESS`, `LIVE`, `TREATMENT`, and the
per-decision claim on `applyAttemptedAt`. These keep shadow and control decisions from touching a
retailer. A request to act on SHADOW, CONTROL or a non-SUCCESS decision → STOP.

MUST NOT change the tags, comment text or behaviour of another live XP as a side effect. The existing
NBM, B&M Pop 1 and B&M Pop 2 tags are read by DS queries and Ops queues; they stay byte-identical
unless that XP's own doc asks for the change.

MUST NOT invent a tag string, an output-field name, a currency list or a cap. Copy them from the doc.
If the doc doesn't say, ask Ops.

## Step 0 — Read the doc

Read the doc by the shared contract. From the properties take `Status`, `XP Name` (derive `<XP>` and
`<xp-short-name>` from it per **Names derived from the doc**) and `Taktile flow slug(s)`. From the
body read:

- **What happens after Taktile decides**: its outcomes table (Outcome · What should happen to the
  retailer · Taktile output · Existing or new action) and its **Proposed approach** (the admin-comment tags,
  the output each outcome reads, the guards such as increase only, currencies and a maximum limit)
  are this skill's input. Ignore the **Example rows** toggle entirely, and skip placeholder rows
- the **Approach at a glance** row for that part: its **Reuse** cell is the part's class
- **Who's included**: for the currencies, and whether retailers can already be on terms
- **Rollout & monitoring**: whether its approach includes a per-XP kill switch (the settings layer
  reports it)
- **Change log**

## Step 1 — Map every outcome and classify (before editing anything)

Tell Ops in plain words what happens to a decision today (from `actions-and-outputs.md`): only a
completed LIVE Treatment decision with a proposed amount reaches the apply step; it raises the limit
if the amount beats the current limit, and otherwise writes one reject comment. Most mismatches come
from there.

Build this table from the doc's table and show it to Ops. Every outcome gets a row, errors and
timeouts included; if the doc has no error row, add one and ask Ops what should happen.

| Outcome (doc) | What the backend will actually do | Matches? | Class |
| ------------- | --------------------------------- | -------- | ----- |

Classify each row with the **What happens after Taktile decides** rules in
`.agents/skills/taktile-xp-discover/references/classification-rules.md`. Do not keep a second list
here.

Write every mismatch into your reply to Ops. For a 🔴 row, say what the XP will do without it (for
example "errors are stored but get no comment"), and STOP unless the approved **Proposed approach**
explicitly accepts that gap. Then offer `taktile-xp-request-new-action`.

Do not edit the approved doc's classification. If your class for a row is worse than the part's
**Reuse** cell, or disagrees with the row's **Existing or new action** cell, STOP and ask Ops and Eng to
correct the doc; the approval covered what the doc said.

## Step 2 — Required inputs

Ask only for what the doc doesn't already say:

- the exact tag string for each outcome, and **who reads these tags** (a Mode queue, a DS query),
  because changing a tag later breaks the reader
- the currencies the XP admits (they must match the **Who's included** rules)
- the maximum limit, if any, in USD
- whether retailers can already be on net terms, and if they are not, whether the NET60 move is wanted
- the rule that tells "no change" from "reject", if the doc has both
- for a live XP: the exact old and new comment text or rejection-reason values

An answer that changes the approved design (a cap, a currency, a tag) is a STOP. Ops and Eng change
the **Proposed approach** themselves and Eng approves again; this skill never edits an approved
approach. Build it after that.

## Step 3 — Change and test

Make only the edits for the rows classified in Step 1, from the closed list in
[references/change-list.md](references/change-list.md), and add the tests it names. Anything else in
those files, or in any other file → STOP.

## Step 4 — Verify

```bash
bazel test --local_test_jobs=1 \
  //backend/backend-net-terms/src/test/kotlin/com/faire/net_terms/limit_increase:backend_net_terms_limit_increase_test \
  //backend/backend-net-terms/src/integrationTest/kotlin/com/faire/net_terms/limit_increase:backend_net_terms_limit_increase_integration_test
bazel build //backend/backend-net-terms/src/main/kotlin:detekt.main_root
```

Use `--local_test_jobs=1`, since parallel itest targets race for the in-process MySQL. If Bazel isn't
set up locally, push and let CI run, and tell Ops.

## Step 5 — Hand back, or open the PR

**Called by `taktile-xp-build`:** do not branch, commit, push or write to Notion. Return the files
changed (or exactly `no change needed`), the production line count, the test results, and the Step 1
table with every mismatch and how it was resolved, the exact tag strings, and who reads them. Build
records these in the doc's **Engineering notes**.

**Run standalone:** branch `<handle>/taktile-<xp-short-name>-07-actions` (names in the shared
contract), branched, pushed and opened per **Branches and PRs** in the shared contract.
The description holds the same hand-back content. Record the PR in a **Change log** row (shared
contract, **Recording PRs**). Do not merge.

Ops follow-ups to state in the reply: set the output node field in Taktile, and tell the tag readers
the new tag strings before go-live.

## STOP points (summary)

- Gate not met.
- Any 🔴 row in Step 1 that the approved **Proposed approach** does not explicitly accept → offer `taktile-xp-request-new-action`.
- A class worse than the doc's **Reuse** cell, or an **Existing or new action** cell that disagrees with the code.
- A request to change a gate, act on shadow, control or an error, or lower a limit.
- A missing tag string, currency list, cap or no-change rule that Ops can't supply.
- An answer that changes the approved design (Step 2).
- Any edit outside the change list.
