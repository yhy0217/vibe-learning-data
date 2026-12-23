---
name: taktile-schema-update
description: Add, change, or retire a field in the Kotlin payload a backend service sends to a Taktile flow, in any product area, with or without a taktile-xp XP doc. Use for requests like "add a field to the <X> Taktile request", "update the Taktile input schema for <flow>", "Taktile wants a new field", or "what does the <flow> Taktile flow receive". Hands back a field-contract table for a human to apply in Taktile; it does not generate schema JSON. For a limit-increase-shaped net-terms XP running through the taktile-xp-* Notion-doc program, use taktile-xp-input-schema instead.
metadata:
  id: d0952ce5-a423-480b-a32c-dcdd6ef492c1
  version: 1
  product_area: NET_TERMS
---

# Taktile schema update (any flow)

Scope: one field, in one Taktile flow's request payload, anywhere in the backend. Not the XP
ramp/rollout lifecycle, not the Notion doc, not schema authored in Taktile itself.

The schema lives in Taktile's workspace, not this repo. Use the Taktile connector read-only: never
generate schema JSON or call a tool that writes (`flows__put_schema`, `flows__edit_node`,
`flows__create_flow_version`, or anything else that creates, edits, publishes, runs or deletes a
flow). A human with Taktile access applies the field contract this skill hands back.

## Step 0 — Scope check

Is this a limit-increase-shaped net-terms XP (decides about one retailer, keyed by retailer token,
answers with `taktile_proposed_credit_limit_usd_cents`, reuses or implements
`LimitIncreaseTaktileFlowRequest`) that is running through the `taktile-xp-*` Notion-doc program (it has
an XP doc, a `taktile-xp-build` stack, or the requester mentions "the XP doc")? If so, STOP and say
to use `taktile-xp-input-schema` instead — it has the net-terms tier rules, the doc gate, and the
catalog this skill does not duplicate. Otherwise continue; that includes a net-terms flow that has
no XP doc (e.g. `CreditSafeTaktileRequest`) and every flow outside net-terms.

## Step 1 — Find the flow's request type

Every Taktile call in the repo goes through `TaktileClient.triggerFlow` with a
`TaktileWorkflowRequest(data = gson.fromJson(gson.toJson(request)), ...)`, where `request` is the
flow-specific Kotlin class and `gson` is the call site's own serializer. Net-terms call sites inject
the `@ForTaktile` Gson; some others (for example the risk IDV client and the Faire Pay services) build
theirs from an injected `GsonBuilder` plus `serializeNulls()`. Note which one the flow you are
editing uses, because Step 4 depends on it. Find it:

```bash
grep -rn "taktileClient\.triggerFlow" --include="*.kt" backend/ core/
grep -rln "@ForTaktile" --include="*.kt" backend/ core/ | grep -v /test
```

Read each call site's `request =` argument back to its declared type. If the flow name or slug the
requester gave matches more than one candidate, or none, STOP and ask which flow and class they mean
— do not guess from naming similarity alone. Say the class and file back in plain language before
continuing ("I'll be editing `CreditSafeTaktileRequest` in `CreditsafeNetTermsService.kt` — that
right?").

## Step 2 — Show what's already sent

No static catalog exists for most families (only net-terms limit-increase has one, in
`backend/backend-net-terms/.agents/skills/taktile-xps/references/input-fields.md`, which this skill
does not touch). Generate the view live instead: list the request class's own fields, and for each
nested object or list, its fields too, down to the Kotlin types the flow's serializer actually writes
(not internal-only properties `@Transient` or excluded by any custom adapter). This is the table Step
6 extends with the new key — build it once here so the new field's row is the only one you add.

## Step 3 — Classify the change

Read [references/classify-change.md](references/classify-change.md). It gives the two axes —
whether the value is already reachable in the backend today, and whether the field's type is shared
by more than one flow — and the four resulting quadrants, including when to propose splitting a
private subtype off a shared one instead of growing the shared type. Pick a quadrant and say which
one, and why, before making any edit. A quadrant that recommends a design choice (the split) is a
proposal to the requester, not a decision you make for them.

## Step 4 — Derive the wire key and make the scoped edits

The wire key comes from the serializer the flow's call site uses (Step 1). The `@ForTaktile` Gson
(`core/vendor/taktile/src/main/kotlin/com/faire/vendor/taktile/TaktileModule.kt`,
`providesGsonForTaktile`) is the convention for the flows that inject it, such as the net-terms
flows:

- Field names become snake_case (`FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES`) unless a field
  already carries `@SerializedName`, which wins.
- `serializeNulls()` is on, so a nullable field is sent as explicit `null`, never omitted.
- `DateTime` serializes via `DateTimeTypeAdapter` (ISO-8601), Wire proto enums serialize as their
  name via `UnfilteredWireMessageTypeAdapterFactory`.

A call site that builds its serializer from an injected `GsonBuilder` plus `serializeNulls()` instead
(the risk IDV client, the Faire Pay services) gets the app-wide snake_case policy
(`core/core-gson/.../BaseGsonModule.kt`) and the app-wide `DateTimeTypeAdapter` and
`UnfilteredWireMessageTypeAdapterFactory` registrations, the same two adapters the Taktile Gson adds.
It can still differ in null handling and in whatever else the app-wide builder registers, and a call
site that injects a plain `Gson` differs again. For those flows, read the call site and the app-wide
Gson registrations to confirm how each field type and null is written before deriving the key and
the schema type, and say which serializer you used in the hand-back.

Derive the Kotlin property name from the wire key the same direction `add-taktile-limit-increase-field`
uses for net-terms (camelCase of the key's last segment; the top-level segment, PascalCased, names a
new nested data class). If no camelCase name round-trips to the exact key asked for, or the field
needs `@SerializedName` to hit an already-fixed key, STOP and ask.

Make only the edits the Step 3 quadrant calls for:

- Enumerate every construction site of the request type first (`grep -rn "<Class>(" backend/ core/`,
  tests included), so nothing stops compiling.
- A **private** type's edits stay inside the one flow's own files and tests.
- A **shared** type's edits touch every construction site the grep found; each one is a live flow this
  change reaches, which Step 5 checks. Do not add net-terms-specific plumbing (NBM/B&M-style
  branching) to a type outside net-terms — mirror whatever branching pattern that type's own
  construction sites already use, or ask if none exists.
- Write tests the way the nearest sibling producer/fetcher in the same package already does; don't
  invent a new test shape. Load `kotlin-testing` if the right source set isn't obvious.

## Step 4b — Make the change safe to roll out (every change)

Read [references/rollout-safety.md](references/rollout-safety.md). Backend pods, the Taktile input
schema and the flow's rules deploy independently, and old and new backend versions serve requests
side by side during every deploy and after every rollback, so the change has to work in every
combination. Before moving on:

- The new property's Kotlin type and failure handling follow that file: nullable when the value can't
  always be derived, `null` rather than a real-looking `false`/`0` for "unknown", and nullable with a
  null check at the read site if the class is also deserialized from stored or queued data.
- The contract will mark the field **not required** in the schema and name a **fallback** for every
  rule that reads it, chosen so the flow decides as it did before the field existed. No safe
  fallback is a STOP.
- A removal, rename or retype is never one step. Plan it as the add-then-remove sequence in that file.
- Write down the rollout order (schema first, backend deploy, verify the field is arriving, then
  rules). Step 6 and Step 8 carry it.

## Step 5 — Blast radius (shared types only)

Skip this step for a private type; Step 4b still applies to it. For a shared type, follow
[taktile-xp/references/live-flow-impact.md](../taktile-xp/references/live-flow-impact.md) to find
every live flow that receives the changed object, read whether its schema already has the field and
whether it rejects unknown keys, and report what has to happen before this deploys. Two differences
for this skill:

- Take the candidate flows from every `triggerFlow` call whose request holds the changed object,
  directly or nested, not from the XP catalog. Step 4's grep finds only constructions of the edited
  class, so also grep for a separate type kept field-for-field equal to it (for example the Faire Pay
  application flow's own retailer type) by searching for the object's field names.
- Put the no-connector fallback (`Unknown — <flow owner>` per flow) in the hand-back and the PR
  description, not in an XP doc.

## Step 6 — Field contract handoff

Produce the table in
[taktile-xp-input-schema/references/field-contract.md](../taktile-xp-input-schema/references/field-contract.md)
for every key the flow sends, built from Step 2's live view plus the new row. Take each type from the
Kotlin declaration under the serializer Step 1 identified, not from that file's net-terms references.
Ignore that file's "pending — do not add to the schema yet" rule for fields this change adds: they go
into the schema first, as not required (Step 4b). Keep its `additionalProperties: false` note, and
use "pending" only for a field this skill STOPped on. Add two columns for rollout safety:

- **Required in schema**: `no` for every field this change adds, and it stays `no`. A field that old
  backend pods, a rollback or a replayed payload can omit must not be required.
- **Fallback when absent**: what every rule reading the field does when it is missing or `null`,
  chosen so the flow decides as it did before the field existed. A new field with no fallback is a
  STOP (Step 4b), not a blank cell.

Follow the table with the rollout order from Step 4b. A human with Taktile access pastes the table
into the flow's input schema; if the flow doesn't exist in Taktile yet, they create it from this
table before any flow-invoking test or staging run.

## Step 7 — Verify

Run targeted validation for the touched project(s) only — the specific test package(s) and the
project's detekt target — not a repo-wide build or test run. Use the active harness (`run-bazel`) to
pick flags; the net-terms itest note about `--local_test_jobs=1` applies there too if you touch that
project.

## Step 8 — Hand back, or open the PR

Open the PR per `AGENTS.md` and `pr-description-backend`, and include Step 6's field contract and
Step 4b's rollout order. A removal, rename or retype is always opened as a draft that names the flow
owners whose sign-off it needs, because those flows can break even when the key is already in their
schema. An addition is also opened as a draft, naming whose sign-off it needs, unless you have
confirmed that every flow it reaches already has the key in its schema or accepts unknown keys. Step
5 confirms that for a shared type; for a private type, check the one flow's schema through the
connector or ask its owner.
