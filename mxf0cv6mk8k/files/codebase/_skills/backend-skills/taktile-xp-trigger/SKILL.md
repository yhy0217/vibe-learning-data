---
name: taktile-xp-trigger
description: Build when and for whom an approved limit-increase-shaped Taktile XP runs (layers 4–6 of the taktile-xp-build stack). Mode A hooks a new XP onto an existing entry point by copying the existing XPs' eligibility evaluator, trigger job, handler, SQS queue, publish hook and trigger-site test. Mode B edits only the eligibility evaluator of a live XP after a change-log entry. Mode C builds a net-new trigger exactly as the approved XP doc's "When they're sent to Taktile" proposed approach specifies, and stops on any gap. Takes an XP doc from the Taktile XP Requests database. Manual invocation only.
disable-model-invocation: true
metadata:
  id: 56ae09ed-7052-42ac-9847-e32a6de0b46d
  version: 4
  product_area: NET_TERMS
---

# Build the trigger and eligibility for a Taktile XP

**What this does, in plain words.** A Taktile XP needs three things on our side before Taktile ever
sees a retailer:

1. **A rule for who is allowed in** (the _eligibility evaluator_).
2. **A background job** that checks the retailer, decides Treatment or Control, gathers the data and
   calls Taktile (the _trigger job and handler_).
3. **A hook**: one or two lines at the moment in the retailer's life where the XP should start, which
   only drops that job on a queue.

This skill builds those, copying the existing XPs' code rather than inventing anything. Background
is in the feature guide `backend/backend-net-terms/.agents/skills/taktile-xps/`
(`references/trigger-points.md`, `references/eligibility-criteria.md`). If the code disagrees with
the guide, the code wins: fix the guide in the same PR and say so.

## Constraints

Manual invocation only. Run this skill only when a human names it, or when `taktile-xp-build` calls
it for layer 4 (evaluator), 5 (job + handler) or 6 (hook).

MUST NOT run until the build gate in `.agents/skills/taktile-xp/references/xp-doc-contract.md`
passes for the **When they're sent to Taktile** and **Who's included** parts.

MUST NOT call Taktile, a model, or any other external service from a hook, and MUST NOT call one
inside a `transactor` block anywhere. A hook only publishes a job. The Taktile call happens in the
job handler, outside any transaction, followed by its own short write transaction.

MUST NOT choose, move or improvise a trigger placement. Mode A uses only the entry points in
`references/existing-entry-points.md`. Mode C implements exactly the approved **Proposed approach**
of **When they're sent to Taktile**: the approved doc is the design. If a placement question comes up
that the doc does not answer, STOP and ask Ops and Eng to settle it in the doc (a comment or an
edit). Never pick an answer yourself.

MUST NOT add another copy of a check that already exists twice (country, reported creation time,
soft-credit-check consent, Open-with-Faire application). Call `BmEligibilityChecks` or reuse an
existing evaluator (`references/evaluator.md`, 2b). If a copy is truly unavoidable, name it in the PR description.

MUST NOT write code comments or `@Suppress`. MUST NOT edit files outside the layer's change list.

MUST NOT write to Notion when `taktile-xp-build` runs this skill: report what to record, and build
writes it. After approval, MUST NOT edit any **Proposed approach**.

## Step 0: Inputs and gate

You need:

- the XP doc URL (ask if missing), read through the Notion MCP from the **Taktile XP Requests** data
  source (`collection://f30f4e8e-8f79-47da-9ddd-872c12d124a2`)
- the layer: `evaluator`, `job`, `hook`, or `all` when run standalone
- `<XP>`, `<Flow>`, `<flow>` and `<yymmdd>`, from `taktile-xp-build`'s shared build context, or
  derived from `XP Name` by the shared contract's **Names derived from the doc** when standalone

Read the doc by `.agents/skills/taktile-xp/references/xp-doc-contract.md` (sections by title,
placeholders, approval, the build gate): **Who's included** (the Treatment / Control split, the rules
table and its **Proposed approach**), **When they're sent to Taktile** (the 🙋 box and its **Proposed
approach**), the **Approach at a glance** rows for both, and **Change log**. Skip placeholder rows and
prompts. The doc names no XP to copy: which existing code you copy comes from this skill's
references and the code, never from an assumption that a similar XP exists.

Then confirm the layers below this one exist on the branch: the settings (`TAKTILE_<XP>_XP_<yymmdd>`,
`TAKTILE_<XP>_SEND_CONTROL_TO_TAKTILE_<yymmdd>`, `USE_TAKTILE_<XP>_DECISION_<yymmdd>`), the storage
registration (`TaktileWorkflowType.<XP>_LIMIT_INCREASE`, `LimitIncreaseWorkflowType.<XP>`) and the
input fetcher (`<Flow>LimitIncreaseTaktileDataFetcher`, whose shape and `produce` signature layer 3
handed back). If one is missing, STOP and name the skill that builds it.

## Step 1: Pick the mode

"The approach" below is the **Proposed approach** of **When they're sent to Taktile**.

| The doc says…                                                                                                         | Mode | Layers                                                                                        |
| --------------------------------------------------------------------------------------------------------------------- | ---- | --------------------------------------------------------------------------------------------- |
| `Status` is `Approved` or `Building`, and the approach reuses an entry point in `references/existing-entry-points.md` | A    | evaluator, job, hook                                                                          |
| `Status` is `Live`, and today's `Change log` row touches **Who's included** only                                      | B    | evaluator only                                                                                |
| The approach describes a new trigger, or one the reference marks _not built_                                          | C    | evaluator, job, hook (Step 6)                                                                 |
| `Status` is `Live`, and today's `Change log` row touches **When they're sent to Taktile**                             | STOP | moving a live XP's trigger is worked out by Ops and Eng in the doc; then build it as Mode C   |
| The approach names the B&M Pop 1 entry point (`RealOnboardingSignupCreditService.pullCreditReport`)                   | STOP | that hook decides whether Experian runs, so a new XP there must be designed with Eng (Mode C) |

If the approach does not clearly name one entry point, or its **Reuse** cell (🟢 / 🟡 for an existing
entry point, 🔴 for a new trigger) contradicts it, STOP and ask Ops and Eng to make the doc say which.
Tell Ops which mode applies, in one sentence and in business words, before doing anything else.

**Overlap check (Modes A and C).** If another live XP already publishes from the same entry point,
both jobs run for the same retailer. The **Who's included** section (its rules or its **Proposed
approach**) must say how the two populations are kept apart (for example, eligibility rules that
cannot both pass). If it does not, STOP and ask Ops to settle it with the DS partner (and any S&O
partners) in the doc. The 24-hour re-trigger guard is per workflow type, so it does not stop two XPs
from both deciding on one retailer.

## Step 2: Layer 4: the eligibility evaluator (Modes A and C)

Layer 4 builds to the fetcher shape layer 3 handed back: when it is **passed in**, the evaluator
returns the sign-up PD score alongside its verdict.

When the **Who's included** rules table has no filled rows, the result's first line is exactly
`no change needed` and its second is `no evaluator` (`evaluator.md` 2d). Otherwise follow
[references/evaluator.md](references/evaluator.md): classify every rule, take the first reuse rung
that fits, write one test per rule, and hand back the evaluator for layer 5.

## Step 3: Layer 5: the trigger job, handler and queue (Modes A and C)

**3a. The job.** New file
`backend/backend-net-terms/backend-net-terms-api/src/main/kotlin/com/faire/net_terms/limit_increase/<flow>/Trigger<Flow>LimitIncreaseTaktileJob.kt`,
copied from `nbm/TriggerNbmLimitIncreaseTaktileJob.kt`: a `data class` with
`val retailerToken: Token<TokenType.RETAILER>` implementing `MqJob`. Add another field only if the
approach names it.

**3b. The handler.** New file
`backend/backend-net-terms/src/main/kotlin/com/faire/net_terms/limit_increase/<flow>/Trigger<Flow>LimitIncreaseTaktileJobHandler.kt`,
built by [references/handler.md](references/handler.md): the NBM handler's nine steps in order, with
the eligibility check taken from layer 4's hand-back (which build forwards even when it dropped
layer 4), the `produce` call from layer 3's, and
`xpBucketing = "<XP>_LIMIT_INCREASE|${arm.name}|${workflowMode.name}"` (the workflow type's name first,
as the live handlers do).

**3c. The queue.** In `backend/backend-net-terms/src/main/kotlin/com/faire/net_terms/NetTermsModule.kt`,
add an `install(AmazonSqsQueueConfig.builder<Trigger<Flow>LimitIncreaseTaktileJob>()...buildModule())`
after the B&M trigger queue, copied from the NBM one: queue name
`trigger-<xp-short-name>-limit-increase-taktile`, `JobPriority.NORMAL`,
`maximumAgeOfOldestJob(Duration.standardHours(1))`, `handlerClass<Trigger<Flow>LimitIncreaseTaktileJobHandler>()`.
Nothing else in the repo lists queue names.

**3d. Tests.** Follow `references/handler-component-test.md` exactly: the setup, the mechanics
table and the `BUILD.bazel` are all there. In short, write a **component** test,
`componentTest/.../limit_increase/<flow>/Trigger<Flow>LimitIncreaseTaktileJobHandlerComponentTest.kt`,
with the NBM test's eight cases (seven when there is no evaluator) plus one more: a recent decision
of another workflow type does not block this XP.

**Do not copy either existing handler test as it stands.** Both are detekt violations kept alive by
the module's baseline, and a copy is a new violation in either test source set.

## Step 4: Layer 6: the hook (Mode A)

Use only the edit pattern `references/existing-entry-points.md` gives for the doc's entry point. In
short, the hook is:

```kotlin
if (settings.selectBucket(TAKTILE_<XP>_XP_<yymmdd>, retailerToken).isExperimentBucket()) {
    jobPublisher.publish(Trigger<Flow>LimitIncreaseTaktileJob(retailerToken = retailerToken))
}
```

placed right after the existing XP's publish, without changing that publish. The bucket check skips
the queue while traffic is 0%; the handler checks again.

**Tests.** Add two cases to the entry point's existing trigger-site test class (named in the
reference), modelled on its current two:

- publishes the new job when the new XP is an experiment, and the existing XP's job is still
  published
- does not publish the new job when the new XP's setting is a plain `false`

## Step 5: Mode B: change eligibility on a live XP

Follow [references/mode-b-live-eligibility.md](references/mode-b-live-eligibility.md). It edits only
the XP's evaluator and its test class.

## Step 6: Mode C: a net-new trigger

Build exactly what the approved approach says, after checking it against the ten-item checklist in
[references/mode-c-net-new.md](references/mode-c-net-new.md). **If any item is missing, vague, or
open to two readings, STOP**, quote the gap, and write the question for Ops and the Eng reviewer to
settle in the doc. Never fill a gap yourself, even with an obvious choice.

## Step 7: Verify

Run the targets for the layer you built (see `run-bazel`):

```bash
bazel test --local_test_jobs=1 \
  //backend/backend-net-terms/src/componentTest/kotlin/com/faire/net_terms/limit_increase/<flow>/...
bazel build //backend/backend-net-terms/src/main/kotlin:detekt.main_root \
  //backend/backend-net-terms/backend-net-terms-api/src/main/kotlin:detekt.main_root
```

`bazel test` on a component package also runs that package's detekt. Add
`//backend/backend-net-terms/src/integrationTest/kotlin/com/faire/net_terms/limit_increase/<flow>/...`
when Step 2 wrote a model-scoring evaluator test there or `taktile-xp-input-schema` added its
fetcher test.

Layer 6 also needs the hook module built and its trigger-site test run. The `backend-risk` trigger
tests live in an auto-expanded target (`backend_risk_integration_test_shard_<n>`), so find the shard
that owns the test file, as `run-bazel` describes, and run only that shard with `--test_filter`:

```bash
bazel build //backend/backend-risk/src/main/kotlin:backend_risk //backend/backend-risk/src/main/kotlin:detekt.main_root
bazel query 'labels(srcs, //backend/backend-risk/src/integrationTest/kotlin/com/faire/risk:backend_risk_integration_test_shard_1)'
bazel test --local_test_jobs=1 //backend/backend-risk/src/integrationTest/kotlin/com/faire/risk:backend_risk_integration_test_shard_<n> \
  --test_filter=com.faire.risk.<TriggerSiteTestClass>
```

Use `--local_test_jobs=1`. Parallel itest targets race for in-process MySQL and fail in about 2s
with an `svcinit` panic. That is contention, not a real failure, so re-run serially. If you cannot
run Bazel locally, push and let CI run, and say so in the PR.

Then read the diff and check:

- [ ] No external call in the hook and none inside a `transactor` block.
- [ ] The handler keeps the nine steps in order.
- [ ] No new copy of the four shared checks; every other copied check is listed for the reviewer.
- [ ] No comments or `@Suppress`; settings referenced by name, slugs never hard-coded.
- [ ] Each layer is under ~150 production lines, or is one class that cannot split (the evaluator,
      the handler), with its count in the reviewer notes.

## Step 8: Hand back, or open the PRs

**Called by `taktile-xp-build`:** do not branch, commit, push or write to Notion. Return, per
layer: the files changed (or a first line of exactly `no change needed`), the production line count,
test results, and the reviewer notes (copied checks, a shared evaluator, overlap with another XP, a
single class over ~150 lines, and for Mode C which part of the approved approach each layer
implements). Layer 4 also returns the evaluator hand-back that layer 5 needs (`evaluator.md` 2d),
after the `no change needed` line when there is no evaluator file to commit. The notes are what build records in the
doc's **Engineering notes**.

**Run standalone:** one PR per layer, stacked on the input layer, branches
`<handle>/taktile-<xp-short-name>-04-eligibility`, `-05-trigger`, `-06-hook` (shared contract), pushed
and opened per **Branches and PRs** in the shared contract. Each description is a short `### Why` paragraph linking the
XP doc, plus the reviewer notes. Record each PR in a **Change log** row (shared contract,
**Recording PRs**). Do not merge.
