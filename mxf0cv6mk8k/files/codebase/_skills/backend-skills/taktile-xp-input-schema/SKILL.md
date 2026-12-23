---
name: taktile-xp-input-schema
description: Build the input-payload piece of an approved limit-increase-shaped Taktile XP. For a new XP, it reuses LimitIncreaseTaktileFlowRequest and adds the flow's own @ProducerGraph data fetcher and request producer, the executor and XP-bucketing qualifiers, the NetTermsModule wiring, and their tests, and decides the fetcher's shape that the eligibility and trigger layers build to. For input fields on a new or live XP, it shows Ops what is already sent, then adds the new fields in the same change by the tier rules of add-taktile-limit-increase-field, or offers request-taktile-limit-increase-field when nothing reaches the value. Always ends with the full field contract for Ops to paste into the Taktile input schema. Stops when the XP needs a new request type. Manual invocation only — run it only when a human names it, or when taktile-xp-build calls it for layer 3 of the stack.
disable-model-invocation: true
metadata:
  id: f7bd3bf8-5125-4b12-a887-214de9590180
  version: 7
  product_area: NET_TERMS
---

# Taktile XP — input schema

The audience is UW Ops, who are semi-technical. Before each step, explain in one sentence what it
does and why. Ask business questions only.

Read these first:

- the feature-guide catalog `backend/backend-net-terms/.agents/skills/taktile-xps/references/input-fields.md`
  (every payload field, with its wire key, type, nullability, source and sensitivity)
- `backend/backend-net-terms/src/main/kotlin/com/faire/net_terms/limit_increase/LimitIncreaseTaktileFlowRequest.kt`
  (the shape itself)

Where the catalog and the code disagree, the code wins. Fix the catalog in the same PR and say so in
the PR description.

## Constraints

Run only when a human names this skill, or when `taktile-xp-build` hands this layer to it.

MUST NOT start until the build gate in `.agents/skills/taktile-xp/references/xp-doc-contract.md`
passes for the **What Taktile receives** part.

MUST NOT choose a design on Eng's behalf. When the **What Taktile receives** row of **Approach at a
glance** is 🔴, build exactly what its approved **Proposed approach** says. A design question it leaves open
(which fields Taktile gets, or where their values come from) is a STOP: ask Ops and Eng to settle
it in the doc (a comment or an edit), then re-read. Implementation details it leaves open are
yours: follow the nearest existing fetcher and producer, and explain the choice in the PR
description.

MUST NOT create a new request type or change the shape of `LimitIncreaseTaktileFlowRequest`. A new
field is added only by the tier rules of `add-taktile-limit-increase-field` (Step 4), read from that
skill's file each time, and scoped to this XP by `references/new-field-scope.md`. MUST NOT restate or
re-derive its tiers here.

MUST NOT generate Taktile schema JSON. The schema lives in Taktile's workspace, not in this repo.
Emit the field contract (Step 5) and let a human with Taktile access apply it.

MUST NOT ask Ops for Kotlin names, types or file paths. Derive them (shared contract) and confirm
them in plain language ("I'll call this flow `SalesBookPli` in the code — OK?"). A new field's
property name is the exception: it goes to the Eng reviewer in the PR description (Step 4).

MUST NOT touch anything outside the closed change lists: Step 3's (mode A), and for each NEW field
in Step 4, the closed change list of the tier it classifies into, as `references/new-field-scope.md`
scopes it. That list's NBM- and B&M-only plumbing is skipped. The trigger job and handler belong
to `taktile-xp-trigger`, the workflow type and slug mapping to `taktile-xp-storage`, and settings to
`taktile-xp-settings`.

MUST NOT write to Notion when `taktile-xp-build` runs this skill: report what to record, and build
writes it. After approval, MUST NOT edit any **Proposed approach**; a design change is Ops and Eng's
to make in the doc.

## Step 0 — Read the doc

Read the doc by the shared contract. From the properties take `Status`, `XP Name` (derive
`<xp-short-name>`, `<Flow>` and `<flow>` from it per **Names derived from the doc**) and `Taktile flow
slug(s)`. From the body read **What Taktile receives** (its fields table and **Proposed approach**),
**Who's included** (does the backend score a model?), **What happens after Taktile decides** (for the
output fields), the **Approach at a glance** row for **What Taktile receives**, and **Change log**.
Skip placeholder rows (italic `e.g.` rows and `…` rows).

## Step 1 — Classify (before anything else)

**Is the XP limit-increase-shaped?** All four must hold:

1. Taktile decides about **one retailer**, and the job is keyed by a retailer token.
2. Taktile's answer is a **proposed net-terms limit** in the output node's
   `taktile_proposed_credit_limit_usd_cents` field (`LimitIncreaseOutputNodeParser.RECOMMENDED_LIMIT_FIELD_NAME`).
3. Every row of the **What Taktile receives** table is either already in `LimitIncreaseTaktileFlowRequest` or
   something `add-taktile-limit-increase-field` can place in one of its tiers.
4. The flow needs no new top-level slot shaped around a different entity, such as an order, a brand,
   an application or a document.

If any of these fails, **STOP**. Explain which one failed, in plain terms: "this XP needs a different
payload, which is a new request type that Ops and Eng need to design together." The approved design
is wrong here, so Ops and Eng reopen **What Taktile receives** themselves (mark it 🔴 and rewrite its
**Proposed approach**, then Eng re-approves). This skill writes nothing in either. Report the finding
for **Engineering notes**. Do not bend the XP to fit.

**Then pick the mode:**

| The doc asks for                                         | Mode                                          |
| -------------------------------------------------------- | --------------------------------------------- |
| A new XP (no data fetcher exists for its flow yet)       | **A** — Steps 2, 3, then 4 for any new fields |
| New or changed input fields on an XP that already exists | **B** — Steps 2 and 4 (no Step 3)             |

Both modes end with Steps 5–7.

## Step 2 — Show what is already sent (always first)

Before anything is added, show Ops the fields the payload **already** carries: the 8 top-level keys
and the leaf fields under each, from `input-fields.md`, checked against the Kotlin. Then map each
**What Taktile receives** row onto that list: **already sent** (no change), or **NEW**. A row's
**Existing or new data**, **Taktile input key** and **Taktile input type** cells are part of the approved
approach. If one disagrees with the code (a row says "existing" but the key is not sent, or the type
is not the Kotlin declaration's JSON type), STOP and ask Ops and Eng to correct the doc. A
`new — field request` row's type cell reads `deliberately unspecified`; that is not a disagreement.

Say plainly:

- **Every flow sends the whole shape.** `LimitIncreaseTaktileFlowRequest` is serialized in full,
  owner name, email and phone included. Reusing it means this flow sends every existing field too,
  not only the ones its rule reads. If Ops or the DS partner object on data-minimisation grounds,
  STOP and report the line for **Open questions & risks** (run standalone, offer to add it through
  `taktile-xp-draft-doc`). Trimming the shared shape is an Eng change, not this skill's.
- A "new" field that Ops wants might be **derivable** from one already sent (a threshold, a bucket, a
  boolean). If so, that belongs in the Taktile rule, not in the payload.

## Step 3 — Mode A: the fetcher and producer pair

Follow [references/mode-a-fetcher.md](references/mode-a-fetcher.md): choose the fetcher's shape
(**not sent**, **passed in** or **scored in graph**) from two questions the approved doc answers,
make its closed list of edits, and add its two tests. The doc names no XP to copy; the shape decides
which file you copy. The shape and why go in the hand-back, for the doc's **Engineering notes**.

**This layer decides the shape; later layers follow it.** The eligibility layer returns the PD score
only when the shape is **passed in**, and the trigger layer calls `produce` with exactly the
signature handed back. Nothing calls the fetcher yet. Say so in the PR description so a reviewer
doesn't flag it as dead code.

## Step 4 — New fields (both modes)

New fields land in **this** layer's change, not in separate PRs: under `taktile-xp-build` that is
the one layer-3 PR, so layers 4–7 stack on a commit that already sends them.

`add-taktile-limit-increase-field` owns the rules for where a field goes, but it is manual-only, so
it is not invoked from here. Instead, open its `SKILL.md` and follow it as a reference. The human's
go-ahead for this skill (naming it, or the "go" in `taktile-xp-build` Step 3) is the explicit
request that skill requires. For each **What Taktile receives** row marked **NEW** in Step 2:

1. Tell Ops the field is placed by the payload's tier rules, and why: where it goes decides who else
   receives it.
2. Classify it by that skill's Step 1. Take the wire key (and so any model name) verbatim from the
   row's **Taktile input key** cell. Take the type from the Kotlin declaration, as that skill says; if
   it is not the row's **Taktile input type**, STOP as in Step 2.
3. **The property name.** Tier 2 copies it from the existing declaration. Tiers 4 and 5 have none, and
   that skill says to ask the caller: here the caller's answer is the approved key, so do not ask Ops.
   Use the camelCase of the key's last segment (`retailer_data.website_url` gives `websiteUrl`), and
   for tier 5's slot the same of its top-level segment, with the data class named per that skill. The
   `@ForTaktile` Gson's `LOWER_CASE_WITH_UNDERSCORES` policy turns the name back into the key, so the
   key fixes the name and nothing is invented. If no camelCase name round-trips to the exact key (a
   digit right after an underscore, say), or for tier 3, whose key `@SerializedName` sets, STOP and
   ask the Eng reviewer for the name. List each name in the PR description for the Eng reviewer.
4. Make the edits [references/new-field-scope.md](references/new-field-scope.md) assigns to the tier:
   this XP's own files and the shared edits the key needs to reach the payload, never the NBM- or
   B&M-only plumbing. Do the same with that skill's tests (its Step 4), and run its Step 6 checks with
   this skill's Step 6. Skip its Step 7: the field ships in this layer's PR (Step 7 below).
5. **Name the new flow.** Its contract text lists the existing flow slugs. Add this XP's slug as
   another consumer of the payload, and add the slug owner to the sign-off list.
6. **Flag live flows.** Each shared edit changes the payload of the live flows named for it in
   `new-field-scope.md`. Check each one in Taktile with
   `.agents/skills/taktile-xp/references/live-flow-impact.md`. Put its table under **Touches live
   flows** in the hand-back and the PR description, and name every flow whose input schema must
   change before this deploys. If a tier needs sign-off (tier 4 always does), say in the hand-back that this layer's
   PR opens as a **draft**, blocked on the owners of those live flows. The Eng reviewer names them;
   never ask Ops. A tier 5 field's cost finding goes in
   the hand-back too.
7. If nothing can reach the value (that skill's STOP), change nothing for that field, offer
   `request-taktile-limit-increase-field`, and mark the field 🔴 in the hand-back. Build nothing that
   depends on it.

## Step 5 — Field contract handoff (always)

Produce the table in [references/field-contract.md](references/field-contract.md) for **every** key
this flow sends. It goes in the PR description and in your reply to Ops.

## Step 6 — Verify

```bash
bazel test --local_test_jobs=1 \
  //backend/backend-net-terms/src/componentTest/kotlin/com/faire/net_terms/limit_increase/... \
  //backend/backend-net-terms/src/integrationTest/kotlin/com/faire/net_terms/limit_increase/...
bazel build //backend/backend-net-terms/src/main/kotlin:detekt.main_root
```

The fetcher integration test is what proves the graph resolves.
`//backend/backend-net-terms/src/main/kotlin:backend_net_terms_producer_graphs` runs in CI only: its
extract script needs bash 4 (`declare -A`) and fails on macOS whatever the change.

Use `--local_test_jobs=1`. Parallel itest targets race for the in-process MySQL and fail in about 2s
with an `svcinit` panic. If Bazel is not set up locally, push and let CI run the tests, and tell Ops
that is what happened.

## Step 7 — Hand back, or open the PR

The hand-back: the files changed (fetcher and fields together), the production line count, test
results, the fetcher shape and why, the fetcher interface name and its exact `produce` signature,
each new field's tier and property name, the **Touches live flows** list, any draft blocker or cost
finding from Step 4, and the Step 5 contract.
With nothing to change (mode B, every row already sent), the result is exactly `no change needed`,
plus the Step 5 contract.

**Called by `taktile-xp-build`:** do not branch, commit, push or write to Notion. Return the
hand-back; build commits it as the layer-3 PR, passes the shape and signature to layers 4 and 5, and
records the Engineering notes.

**Run standalone:** branch `<handle>/taktile-<xp-short-name>-03-input` (shared contract), stacked
on the storage branch, pushed and opened per **Branches and PRs** in the shared contract, as a draft
if Step 4 says so. The description holds the hand-back and the note that the trigger PR wires the
fetcher. Record the PR in a **Change log** row (shared contract, **Recording PRs**), and offer the
shape choice for **Engineering notes**. Do not merge.

## STOP points (summary)

- Gate not met.
- A 🔴 **Proposed approach** leaves something open, or a table cell disagrees with the code.
- Not limit-increase-shaped (Step 1), meaning a new request type is needed.
- The sign-up PD score is wanted for a population DS hasn't confirmed (Step 3).
- Ops or DS object to sending the whole shared shape (Step 2).
- Any edit outside Step 3's list or a NEW field's scoped tier change list (Step 4).
- A new field's property name the approved key does not fix (Step 4).
