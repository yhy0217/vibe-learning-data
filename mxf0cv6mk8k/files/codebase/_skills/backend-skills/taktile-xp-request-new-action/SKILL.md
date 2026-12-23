---
name: taktile-xp-request-new-action
description: Draft a "New action request" for a Taktile XP outcome that needs a backend action that does not exist yet (for example switching payment terms, blocking an account, commenting on a Taktile error, or lowering a limit). Writes a Notion page, linked from the XP doc (from the "What happens after Taktile decides" proposed approach while the doc is still in review, or from Engineering notes and a Change log row once it is approved), that Ops and Eng shape together - the action, business rule, outcome mapping, guards, blast radius, owning team, a proposed approach and open questions, for Eng to comment on and edit. Optionally opens a draft skeleton PR holding only an interface, a not-implemented stub and failing tests that describe the behaviour, for Eng to fill in. Never implements the action. Manual invocation only - run it only when a human names it, or when taktile-xp-actions or taktile-xp-draft-doc hands off to it.
disable-model-invocation: true
metadata:
  id: dbc503ad-95f6-4f7d-b172-adece91e17a2
  version: 5
  product_area: NET_TERMS
---

# Taktile XP — request a new backend action

New backend actions are a scoped Eng ask. This skill writes the ask well enough for Eng to size it
without a discovery round-trip, as a page Ops and Eng then work on together. Optionally it also gives
Eng a draft PR to start from. The audience is UW Ops; ask business questions only.

## Constraints

This skill MUST NOT implement the action. No call site, no Guice binding, no real logic, no change
to `ApplyLimitIncreaseDecisionJobHandler`, `TaktileLimitIncreaseOutcomeHandler` or any existing class.
The skeleton PR (Step 5) adds new files only, and nothing in production can reach them.

MUST NOT invent answers. `Unknown — <who can answer>` is a valid answer, and a useful one. A
made-up blast radius or owner sends Eng down the wrong path.

MUST NOT settle the design. The request's **Proposed approach** is a starting point from the code
for Ops and Eng to iterate on in comments and edits; it never picks between real alternatives on
Eng's behalf. List those as open questions instead.

MUST NOT write to Notion or open a PR before showing the draft and getting an explicit "yes" from the
caller. Both are visible to other people.

MUST NOT use `@Disabled` or `@Ignore` for the pending tests. In this repo those mark quarantined
flaky tests that have a ticket (`backend-quarantine-flaky-test`). The skeleton's tests fail on purpose,
and the PR stays a draft.

MUST NOT edit any **Proposed approach** once the XP doc's `Status` is `Approved` or later; record in
**Engineering notes** and a **Change log** row instead (Step 4).

MUST NOT set the XP doc's `Status` or any other property, tick a Reviews box, edit the **Example
rows** toggle or the 🔒 / ⚠️ callouts. Everything written to either page reads as normal doc content
for people, never as notes addressed to Claude.

## Step 1 — Confirm the action really is new

Read `backend/backend-net-terms/.agents/skills/taktile-xps/references/actions-and-outputs.md`,
including "Decisions that never reach the apply step". The limit-increase apply path can do only
these:

1. move a retailer to NET60 when they are not on net terms (`AdminRetailerTermsService.changePaymentTerm`)
2. raise the terms limit (`AdminRetailerTermsService.setTermsLimit`, which emails the retailer)
3. write an admin comment (`RetailerCommentService.addComment`)
4. record the outcome in `LimitIncreaseDecisionMetadata`

All four run only for `SUCCESS` + `LIVE` + `TREATMENT` decisions, inside
`ApplyLimitIncreaseDecisionJobHandler`. If the outcome fits one of them, this is not a new action;
send the caller back to `taktile-xp-actions`.

It **is** new when it needs:

- a different action (payment-terms switch, account block, verification decision, order change), or
- one of the existing actions at a point the apply job doesn't reach: a Taktile `ERROR` or
  `CANCELED`, a webhook that never arrives, a missing output, or a SHADOW or CONTROL decision.

If something similar exists elsewhere (for example the IDV confirm/reject actions in
`RealVerificationsVendorService` and `IdvAdminCommentsManager`), name it. Eng may reuse it, but it is
outside the LI pipeline, so it is still a new action here.

## Step 2 — Gather

Read the XP doc by `.agents/skills/taktile-xp/references/xp-doc-contract.md`: `XP Name`, and in
**What happens after Taktile decides** the outcomes table's `new` rows and its **Proposed approach**
(skip placeholder rows and the **Example rows** toggle), plus **Open questions & risks**.

Ask for everything below in **one** message, grouped by heading. Take whatever the caller or the XP
doc already answers, and ask only for the rest. Record `Unknown — <who can answer>` where nobody knows.

- **Action:** what should happen to the retailer, in plain words.
- **Business rule:** exactly when it fires (which Taktile outcome, what conditions), and why.
- **Outcome mapping:** each outcome → action → parameters (amounts, target payment term, comment
  text and tag).
- **Guards:** limits that must hold (caps, "only if currently X", currencies, once per retailer?),
  and what happens when a guard fails.
- **Blast radius:**
  - retailers per week at full traffic
  - is it reversible, and by whom?
  - does it change credit, payment terms, account status or money movement?
  - does the retailer see it (email, UI)?
  - which other flows share the code path?
- **Owning team / domain:** whose code would own the action. Suggest the owning service by searching
  the code (for example `AdminRetailerTermsService` for payment terms) and `CODEOWNERS`; the caller
  confirms it.
- **Deadline,** and what it blocks.

If the action changes credit, payment terms or account status, recommend an **Eng office hour before
the XP doc goes to Eng review**. That is the agreed rule for 🔴 work. Record the link if one was held.

## Step 3 — Draft the request (show it; don't write yet)

Show the page body in the conversation using exactly this skeleton. The **Proposed approach** is a
first sketch from the code (the closest existing capability, the likely owning class, how it would
be reached from the outcome), written plainly so Eng can edit it; real choices go under **Open
questions**, each with who can answer.

```markdown
**XP doc:** <XP doc URL> · **Requested by:** <name> · **Date:** <yyyy-mm-dd>
**Status:** Open — Ops and Eng are shaping this together

## What we want

<the action, in plain language>

## When it fires

<the business rule: which outcome, what conditions, and why>

## Outcome mapping

| Taktile outcome | Action | Parameters | Tag / comment |
| --------------- | ------ | ---------- | ------------- |

## Guards

| Guard | Rule | If it fails |
| ----- | ---- | ----------- |

## Blast radius

- Volume per week: …
- Reversible? By whom? …
- Changes credit / payment terms / account status / money? …
- Retailer-visible? …
- Shared code paths and other XPs affected: …

## Owning team / domain

<team, service or class, module> — confirmed by <name> / Unknown

## What exists today and why it doesn't fit

<closest existing capability, from Step 1>

#### 🧩 Proposed approach

<first sketch from the code, for Eng to edit>

## Open questions

1. <question> — <who can answer>

## Skeleton PR

<draft PR link, or "not requested">
```

## Step 4 — Write it to Notion (only after a "yes")

- Create the page as a **child of the XP doc**, titled `New action request — <XP Name>: <action, 3–6
words>`. If the Taktile XP Requests workspace has a **New action request** template, use it and
  keep the headings above.
- Link it from the XP doc with this text, where _New action request: <action>_ is a link to the new
  page: "The <outcome> outcome needs a new backend action, which Ops and Eng are working out in
  _New action request: <action>_. Nothing that depends on it is built until it is agreed and
  built." Re-fetch the doc's `Status` first; it decides where the text goes:
  - **`Draft`, `Ops/DS/S&O review` or `Eng review`** (the design is still open): one paragraph at the end of
    the **Proposed approach** of **What happens after Taktile decides** (replace a lone `…`
    placeholder, keep the italic prompt). Add each open question that blocks the XP to **Open
    questions & risks** as one line with who can answer it, linking the request page.
  - **`Approved`, `Building` or `Live`** (the approach is the approved design): leave every
    **Proposed approach** as it is. Add the text, and the blocking open questions, as one entry in
    the **Engineering notes** toggle, and append one **Change log** row (today, "New action request
    opened: <action>", What happens after Taktile decides, no PR, **Reviewed by** left for Eng). Tell
    Ops plainly that the approved design does not cover this action: Ops and Eng change the approach
    themselves and Eng approves again, and until then `taktile-xp-build` keeps stopping on this
    outcome.
- Re-fetch before each edit and use one targeted edit per block, as
  `taktile-xp-draft-doc/references/notion-contract.md` describes. Touch nothing else in the XP doc.

## Step 5 — Optional skeleton PR (only if the caller asks)

Ask once: "Do you want a draft skeleton PR for Eng to start from?" If yes, show the planned files
and get a second "yes" before pushing.

**Branch:** `<handle>/taktile-<xp-short-name>-<action>-skeleton` (all lowercase; `<handle>` and
`<xp-short-name>` per the shared contract's **Names derived from the doc**), from fresh green per
**Branches and PRs**. It is **not** part of the XP's build stack. Base `main`.

**Files.** New files only. The default package is `com.faire.net_terms.limit_increase` in
`backend/backend-net-terms`. If Step 2 named a different owning module, say that Eng may move it, but
don't add module dependencies to put it there.

1. `src/main/kotlin/com/faire/net_terms/limit_increase/TaktileXp<Action>Action.kt`, holding:

   - `internal enum class TaktileXp<Action>Outcome`, with one value per row of the request's outcome
     mapping and guards (e.g. `APPLIED`, `SKIPPED_NOT_ON_POS`)
   - `internal interface TaktileXp<Action>Action` with one function, e.g.
     `fun apply(retailerToken: Token<RETAILER>, vendorDecisionId: String, <parameters from "Outcome mapping">): TaktileXp<Action>Outcome`
   - `@Singleton internal class RealTaktileXp<Action>Action @Inject constructor() : TaktileXp<Action>Action`,
     whose override body is `TODO("Not implemented: <New action request URL>")`. detekt's
     `NotImplementedDeclaration` is inactive in `detekt.yaml`, and override parameters are exempt
     from `UnusedParameter`.

   Add no binding in `NetTermsModule` and no call site. Write no comments; the `TODO` message carries
   the link.

2. `src/test/kotlin/com/faire/net_terms/limit_increase/RealTaktileXp<Action>ActionTest.kt`, a flat
   JUnit 4 class like `LimitIncreaseAdminCommentTagsTest` (`@TagProductArea(ProductArea.NET_TERMS)`,
   `ProductAreaTestSpanTagRule`). Give it **one test per row** of the request's "Outcome mapping" and "Guards", named after the business
   rule (e.g. `` `moves POS retailer to HOP when Taktile approves` ``). Each test constructs
   `RealTaktileXp<Action>Action()`, calls `apply` with fixture input, and asserts the expected
   `TaktileXp<Action>Outcome`. Every test fails today with `NotImplementedError`. Eng adds the
   side-effect assertions as part of implementing.

`backend_net_terms` and `backend_net_terms_limit_increase_test` both pick up new files in their
package, so no `BUILD.bazel` change is needed. Check that it compiles, and that the tests fail only
with `NotImplementedError`:

```bash
bazel build //backend/backend-net-terms/src/main/kotlin:backend_net_terms \
  //backend/backend-net-terms/src/main/kotlin:detekt.main_root
bazel test //backend/backend-net-terms/src/test/kotlin/com/faire/net_terms/limit_increase:backend_net_terms_limit_increase_test
```

**PR.** Push it and open it **as a draft** per **Branches and PRs** in
`.agents/skills/taktile-xp/references/xp-doc-contract.md` (with the link fallback, ask Ops to tick
"Create draft pull request"). Title `[Draft skeleton] <action> for Taktile XP <XP Name>`. The
description holds the request link, the outcome/guard table, and this sentence: "Draft by design: the
tests fail until Eng implements the action. Do not mark ready or merge as-is." Put the PR link on the
request page's **Skeleton PR** line, and add a **Change log** row to the XP doc with the PR (shared
contract, **Recording PRs**).

## Step 6 — Hand back

Tell the caller:

- the request page link, or the draft text if they declined writing to Notion
- the skeleton PR link, if one was opened
- that Eng comments on and edits the request page with Ops until the approach is agreed
- that the XP's dependent pieces stay unbuilt until the action is built in a merged PR that the XP
  doc's **What happens after Taktile decides** approach links (or the approach defers that outcome
  out of this build), and the doc is `Approved`; `taktile-xp-actions` and `taktile-xp-build` STOP on
  this outcome until then.

## STOP points (summary)

- The action already exists (Step 1) → back to `taktile-xp-actions`.
- No "yes" to the Notion write or to the PR → output the draft in the conversation only.
- Any request to implement, bind or call the action.
