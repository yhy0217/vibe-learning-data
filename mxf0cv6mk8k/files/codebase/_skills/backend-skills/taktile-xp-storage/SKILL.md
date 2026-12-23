---
name: taktile-xp-storage
description: Register a new limit-increase-shaped Taktile XP with the shared limit-increase decision pipeline (layer 2 of the taktile-xp-build stack). Adds the TaktileWorkflowType value, the LimitIncreaseWorkflows.TYPES entry, the LimitIncreaseWorkflowType slug mapping, the getLimitIncreaseFlowSlugs entry that makes the shared outcome handler claim the flow's webhooks, and fail-closed apply branches. Takes an approved XP doc from the Taktile XP Requests database. Stops when the XP is not limit-increase-shaped. Manual invocation only.
disable-model-invocation: true
metadata:
  id: c2ddb8fb-2d7f-452c-a364-f9eebd92b5b8
  version: 5
  product_area: NET_TERMS
---

# Register a new XP with the shared limit-increase pipeline

**What this does, in plain words.** Every Taktile decision is stored in one shared table,
`taktile_decisions`, with a `workflow_type` label saying which XP it belongs to. When Taktile
finishes, it calls our webhook, and each pipeline checks the flow name (the _slug_) to decide whether
the webhook is theirs. This skill gives the new XP its label and puts its slug on the
limit-increase list, so the existing limit-increase pipeline stores, fetches and (later) applies its
decisions. Nothing new gets built: five small edits across six existing files.

Background on the pipeline lives in the feature guide
`backend/backend-net-terms/.agents/skills/taktile-xps/` (see `references/storage-and-pipeline.md`).
If the code below disagrees with the guide, the code wins: fix the guide in the same PR and say so in
the PR description.

## Constraints

Manual invocation only. Run this skill only when a human names it, or when `taktile-xp-build` calls
it for layer 2 of its stack.

MUST NOT run until the build gate in `.agents/skills/taktile-xp/references/xp-doc-contract.md`
passes for the `What happens after Taktile decides` and `Data in Snowflake` parts (the outcomes
and the outputs DS needs decide the storage shape).

MUST NOT create a table, a migration, a new `DbEntity`, a new outcome handler, a new fetch or apply
job, or a new metadata class. `workflow_type` is a varchar column, so a new enum value needs no
migration. If the XP seems to need any of these, it is not limit-increase-shaped: STOP (Step 1).

MUST NOT let a decision of the new type change a retailer's limit in this PR. The apply branches
added here are fail-closed placeholders (`-> false` and `-> return null`, whatever the input).
`taktile-xp-actions` replaces them in layer 7 with the currencies and tag base the approved doc
chose, and `taktile-xp-go-live` will not start a first launch while either is still a placeholder.

MUST NOT invent the Taktile flow slug or the setting that holds it. Both come from layer 1
(`taktile-xp-settings`). If `TaktileLimitIncreaseSetting` has no `TAKTILE_<XP>_WORKFLOW` setting
yet, STOP and say the settings layer has to exist first.

MUST NOT write code comments or `@Suppress`, and MUST NOT edit anything outside the change list in
Step 3.

## Step 0: Inputs and gate

Ask for the XP doc URL if you were not given one. Read it through the Notion MCP. The doc is a row of
the **Taktile XP Requests** data source (`collection://f30f4e8e-8f79-47da-9ddd-872c12d124a2`).

Check, and STOP with a plain explanation if any fails:

1. The shared build gate (skip when `taktile-xp-build` already ran it).
2. The XP fits the shared `taktile_decisions` tables. The approved **Proposed approach** of `What
happens after Taktile decides` is the design: STOP if it chooses another storage shape (its own
   table, entity or pipeline). The **Engineering notes** are context: a rejected alternative
   recorded there is not a blocker. If they contradict the approach's choice, STOP and ask Eng which
   is current.
3. `Data in Snowflake` needs nothing this layer can't give. Registering the type (Step 3) is what
   lands every node's raw output in the shared node-data table and S3, so `existing` rows need no
   other edit. STOP only when its approved **Proposed approach** needs a new table, column or loader
   in this repo that no merged PR has built: name it, as Eng work outside this change list. Work the
   approach gives DS outside this repo is not a blocker; return it in the hand-back (Step 6).
4. Every action in the outcomes table of `What happens after Taktile decides` is a limit-increase
   action (see Step 1). A `new` row that the section's approved **Proposed approach** defers out of
   this build doesn't count.
5. The settings layer exists: `TaktileLimitIncreaseSetting` declares `TAKTILE_<XP>_WORKFLOW` with
   the slug in the doc's `Taktile flow slug(s)` property. Read the setting name from the code.

Read the doc by `.agents/skills/taktile-xp/references/xp-doc-contract.md`, ignoring placeholders
and the "Example rows" toggle.

Ops never has to give you a Kotlin name. Use the `<XP>` that `taktile-xp-build` passes, or derive
it by the shared contract when standalone, and confirm `TAKTILE_<XP>_WORKFLOW` exists. Then tell
Ops in one sentence what the new label will be, because DS reads it in Snowflake and it cannot be
renamed later.

## Step 1: Classify (do this before any edit)

| The XP…                                                                                                                                                                                                                                                                                               | Class | What happens                                                             |
| ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----- | ------------------------------------------------------------------------ |
| decides about one **retailer** (entity id = retailer token), runs **async** with the result via webhook, returns its proposed limit in the `output` node under `taktile_proposed_credit_limit_usd_cents`, and only raises the net-terms limit (with the NET60 upgrade) and/or writes an admin comment | 🟢    | Steps 2–5                                                                |
| is all of the above, but is a new **cohort** of an XP that already has a workflow type (the way B&M Pop 1 and Pop 2 share `BM_LIMIT_INCREASE` and are told apart by `LimitIncreaseDecisionMetadata.bmPopulation`)                                                                                     | 🔴    | STOP: Eng must design whether it gets its own type or a population value |
| needs any other action (payment-terms switch, block, confirm, notify, order release…), another output field, another entity (brand, order), a sync flow, or its own tables                                                                                                                            | 🔴    | STOP: not limit-increase-shaped                                          |

A 🔴 means the XP needs its own outcome, fetch and apply pipeline. That is the generic-storage work
Package B deferred, so it is an Eng project, not a skill run. When you STOP:

- Change nothing.
- Name the row that matched and the doc section it came from.
- Offer `taktile-xp-request-new-action` if the blocker is an action. If it is storage, say the
  storage shape needs Eng design, agreed in the doc's `What happens after Taktile decides` approach
  and Engineering notes before the doc is approved again.
- Do not re-classify to find a row that fits.

## Step 2: Names

| Thing                             | Rule                                                 | Example (`<XP>` = `SALES_BOOK_PLI`) |
| --------------------------------- | ---------------------------------------------------- | ----------------------------------- |
| `TaktileWorkflowType` value       | `<XP>_LIMIT_INCREASE`, matching `NBM_LIMIT_INCREASE` | `SALES_BOOK_PLI_LIMIT_INCREASE`     |
| `LimitIncreaseWorkflowType` value | `<XP>`                                               | `SALES_BOOK_PLI`                    |
| Slug setting (layer 1)            | `TAKTILE_<XP>_WORKFLOW`                              | `TAKTILE_SALES_BOOK_PLI_WORKFLOW`   |

Show the three names to Ops in one line before editing.

## Step 3: Closed change list

Make exactly these edits. Append each new entry after the existing ones. Edit nothing else.

1. **The label.**
   `backend/backend-persistence/src/main/kotlin/com/faire/taktile/persistence/TaktileWorkflowType.kt`:
   add `<XP>_LIMIT_INCREASE`.

2. **Limit-increase membership.**
   `backend/backend-net-terms/src/main/kotlin/com/faire/net_terms/limit_increase/LimitIncreaseWorkflows.kt`:
   add `TaktileWorkflowType.<XP>_LIMIT_INCREASE` to `TYPES`. This one set gates both
   `FetchLimitIncreaseDecisionDataJobHandler` (it aborts any type outside the set) and
   `LimitIncreaseDecisionDataCollectionTask` (the daily safety net only re-fetches types in the set).
   No edit to either class is needed.

3. **Slug mapping.**
   `backend/backend-net-terms/src/main/kotlin/com/faire/net_terms/limit_increase/LimitIncreaseTaktileClient.kt`:
   add `<XP>` to `enum class LimitIncreaseWorkflowType`, and a branch in `flowSlugSetting` copied from
   `NON_BRICK_AND_MORTAR`: `require(bmPopulation == null)` with the same message shape, returning
   `TaktileLimitIncreaseSetting.TAKTILE_<XP>_WORKFLOW`. Only the two B&M cohorts take a
   `BmPopulation`.

4. **Webhook claim.**
   `backend/backend-net-terms/backend-net-terms-settings/src/main/kotlin/com/faire/net_terms/TaktileLimitIncreaseSetting.kt`:
   add `settings.get(TAKTILE_<XP>_WORKFLOW)` to `getLimitIncreaseFlowSlugs`. This one line does two
   jobs, and both matter:

   - `TaktileLimitIncreaseOutcomeHandler` claims the webhook, moves the decision out of `PENDING`, and
     on SUCCESS publishes `FetchLimitIncreaseDecisionDataJob`.
   - `RealVerificationsVendorService.handleDecisionOutcome` (IDV, in `backend-risk`) **skips** it. The
     IDV handler is a catch-all: it processes every slug that is not Creditsafe and not on this list.
     Forgetting this line sends the new XP's webhooks into IDV processing.

   The Creditsafe and Faire Pay handlers match their own slugs only, so they need no change.

5. **Fail-closed apply branches.** Adding the enum value breaks two exhaustive `when`s. Give each a
   branch that refuses to act:

   - `ApplyLimitIncreaseDecisionJobHandler.isCurrencySupported`:
     `TaktileWorkflowType.<XP>_LIMIT_INCREASE -> false`
   - `LimitIncreaseAdminCommentTags.getTagOrNull`:
     `TaktileWorkflowType.<XP>_LIMIT_INCREASE -> return null`

   **Why these live here and not in `taktile-xp-actions`.** The compiler forces a branch in the same
   PR as the enum value. Which currencies the XP may act on, and which hashtag it writes, are action
   decisions: they change what happens to a retailer's credit, so they belong in layer 7 with the
   apply-handler test that proves them. Until then, a LIVE decision of the new type is skipped at the
   currency gate, before the tag lookup, so nothing is written and no job aborts. Say this in the PR
   description so the reviewer knows the `false` and `null` are deliberate and short-lived. Write
   them exactly as above, with no condition: go-live reads an unconditional `false` or `return null`
   on this type's branch as "the actions layer has not run".

Let the compiler find every exhaustive `when` on the two enums: after edits 1 and 3, build
`//backend/backend-net-terms/src/main/kotlin:backend_net_terms` and read the "'when' expression must
be exhaustive" errors. On 2026-10-16 there are exactly three: `flowSlugSetting` (edit 3),
`isCurrencySupported` and `getTagOrNull` (edit 5). Any other one is outside this change list: STOP
and ask Eng which skill owns it.

The edits are about 10 production lines.

## Step 4: Tests

Follow `kotlin-testing` for style. Add cases to the existing classes below; do not create new test
classes. All paths are under `backend/backend-net-terms/src/`.

| Test class (path)                                                                            | Case to add                                                                                                                                                                                             | Bazel target                                                                                                                                  |
| -------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------- |
| `test/.../limit_increase/LimitIncreaseTaktileClientUnitTest`                                 | `<XP>` dispatches to the new slug's default value; `<XP>` with a `BmPopulation` throws                                                                                                                  | `//backend/backend-net-terms/src/test/kotlin/com/faire/net_terms/limit_increase:backend_net_terms_limit_increase_test`                        |
| `test/.../limit_increase/LimitIncreaseAdminCommentTagsTest`                                  | `getTagOrNull(<XP>_LIMIT_INCREASE, null, APPROVE)` and `REJECT` are null (layer 7 changes these)                                                                                                        | same as above                                                                                                                                 |
| `componentTest/.../limit_increase/TaktileLimitIncreaseOutcomeHandlerComponentTest`           | a SUCCESS webhook with the new slug moves a PENDING `<XP>_LIMIT_INCREASE` decision to SUCCESS                                                                                                           | `//backend/backend-net-terms/src/componentTest/kotlin/com/faire/net_terms/limit_increase:backend_net_terms_limit_increase_component_test`     |
| `componentTest/.../limit_increase/TaktileLimitIncreaseOutcomeHandlerJobPublishComponentTest` | a SUCCESS webhook with the new slug publishes `FetchLimitIncreaseDecisionDataJob`                                                                                                                       | same as above                                                                                                                                 |
| `integrationTest/.../limit_increase/FetchLimitIncreaseDecisionDataJobHandlerIntegrationTest` | a `<XP>_LIMIT_INCREASE` decision passes the `TYPES` guard and persists its node rows. Give `seedDecision` a `workflowType` parameter defaulting to `NBM_LIMIT_INCREASE`, rather than copying the helper | `//backend/backend-net-terms/src/integrationTest/kotlin/com/faire/net_terms/limit_increase:backend_net_terms_limit_increase_integration_test` |
| `integrationTest/.../limit_increase/LimitIncreaseDecisionDataCollectionTaskTest`             | a SUCCESS `<XP>_LIMIT_INCREASE` decision with no output node is re-published                                                                                                                            | same as above                                                                                                                                 |
| `integrationTest/.../limit_increase/ApplyLimitIncreaseDecisionJobHandlerIntegrationTest`     | a LIVE TREATMENT SUCCESS `<XP>_LIMIT_INCREASE` decision is skipped: the limit is unchanged and no admin comment is written (layer 7 flips this)                                                         | same as above                                                                                                                                 |

The outcome-handler component test also covers the IDV skip. Both handlers call the same
`getLimitIncreaseFlowSlugs`, so a slug the LI handler claims is a slug IDV ignores. No `backend-risk`
test changes.

Seed decisions with `DbTaktileDecision.Factory`, as the neighbouring tests do. Use the new slug
setting's default value, `TaktileLimitIncreaseSetting.TAKTILE_<XP>_WORKFLOW.metadata.defaultValue`, as
the flow string so the test breaks if the two drift. `LimitIncreaseTaktileClientUnitTest` mocks
`Settings`, so also stub `settings.get(TAKTILE_<XP>_WORKFLOW)` in its `setUp`.

## Step 5: Verify

```bash
bazel test --local_test_jobs=1 \
  //backend/backend-net-terms/src/test/kotlin/com/faire/net_terms/limit_increase/... \
  //backend/backend-net-terms/src/componentTest/kotlin/com/faire/net_terms/limit_increase/... \
  //backend/backend-net-terms/src/integrationTest/kotlin/com/faire/net_terms/limit_increase/... \
  //backend/backend-persistence/src/componentTest/kotlin/com/faire/taktile/persistence:backend_persistence_taktile_component_test
bazel build //backend/backend-net-terms/src/main/kotlin:detekt.main_root \
  //backend/backend-net-terms/backend-net-terms-settings/src/main/kotlin:detekt.main_root \
  //backend/backend-persistence/src/main/kotlin:detekt.main_root \
  //backend/backend-risk/src/main/kotlin:backend_risk
```

`backend_risk` is built because `RealVerificationsVendorService` reads the slug set, so a broken
settings module fails there too.

Use `--local_test_jobs=1`. Parallel itest targets race for in-process MySQL and fail in about 2s
with an `svcinit` panic. That is contention, not a real failure, so re-run serially before
investigating. If you cannot run Bazel locally, push and let CI run, and say so in the PR.

Then check, by reading the diff:

- [ ] Six production files changed (the five edits in Step 3), no more.
- [ ] No migration, entity, handler or job was added.
- [ ] Both apply branches are fail-closed.
- [ ] The slug setting is referenced, never a hard-coded slug string.

## Step 6: Hand back, or open the PR

**Called by `taktile-xp-build`:** do not branch, commit or open a PR; the build skill does that.
Return the three names from Step 2, the production line count (expect about 10), the test results,
any Data in Snowflake work left to DS (Step 0) with whether it must exist before shadow, and this
sentence for the PR description: "`isCurrencySupported` returns `false` and
`getTagOrNull` returns `null` for `<XP>_LIMIT_INCREASE` on purpose, so no decision of this type can
be applied until the actions PR sets them." Write nothing to Notion; the build skill records the PR.
If `<XP>_LIMIT_INCREASE` is already registered in all five places, change nothing and report
exactly `no change needed`.

**Run standalone:** branch `<handle>/taktile-<xp-short-name>-02-storage` (all lowercase) stacked on
the settings branch, pushed and opened per **Branches and PRs** in the shared contract. Its base is
the settings PR, or `main` once that has merged. The
description is a short `### Why` paragraph linking the XP doc, plus the sentence above. Then, after
a yes, record the PR in a **Change log** row (today, "Registered the XP's decisions with the shared
decision pipeline", What happens after Taktile decides and Data in Snowflake, the PR,
**Reviewed by** left for Eng). That is the only Notion write this skill makes. Tell Ops about any
Data in Snowflake work left to DS. Do not merge.
