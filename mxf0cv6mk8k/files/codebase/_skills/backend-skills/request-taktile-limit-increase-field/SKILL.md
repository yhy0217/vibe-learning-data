---
name: request-taktile-limit-increase-field
description: Write an engineering request to add a field to the Taktile limit-increase flow payload when nothing in the backend can reach the value at trigger time — it needs a new query, a new external call, a new computation, or a source that does not exist yet. Produces a structured request only; writes no code and no Taktile schema. Manual invocation only. Reachability is the test, not storage. Do not use this when the value is already on the retailer record, already in the payload we build, or reachable by re-running an existing pipeline such as a sign-up model score — those belong to add-taktile-limit-increase-field.
disable-model-invocation: true
metadata:
  id: 02c424b3-1ed9-4beb-9e39-b34578df320c
  version: 2
  product_area: NET_TERMS
---

# Request a new field for the Taktile limit-increase payload

Use this when nothing in the backend can reach the value when the limit-increase job runs — it needs
a new query, a new external call, a new computation, or a source that does not exist yet.

**Unpersisted is not the same as unreachable.** A sign-up model score is persisted nowhere, yet
re-running the sign-up pipeline reaches it, so it belongs to `add-taktile-limit-increase-field` as a
tier 3 change. Check reachability, not storage, before using this skill.

This skill does not do the work. It writes the request so an engineer can scope it without a
discovery round-trip.

## Constraints

Manual invocation only. Run this skill only when the caller names it explicitly in their message. If
someone describes a situation that seems to fit but does not name it, do not invoke — ask which
skill they want.

This skill produces a written request and NOTHING else. MUST NOT edit Kotlin. MUST NOT write Taktile
schema. MUST NOT state a JSON type or nullability for the new field — both fall out of _how_ the
value ends up being sourced, which is the open question this request exists to answer. A guessed
type applied to the Taktile schema early is precisely what causes production errors.

MUST NOT invent answers to the questions below. Unknown is a valid and useful answer; a fabricated
one sends the engineer down the wrong path.

The request MUST state that the field's type and nullability are deliberately unspecified, and that
the Taktile schema must not be updated until sourcing is settled.

## Gather

Ask for each of these. Record "unknown" where the caller does not know — that is information, not a
gap to paper over. Ask them all in a single message, grouped by the headings below, so the caller can
answer in one pass. If the caller's opening message or any reply already answers some of them — a
pasted thread, say — take those answers and ask only for what remains. If they already answer
everything, skip the gathering message entirely and go straight to output.

### What and why

- What the field represents, in plain terms.
- What decision it feeds. Which rule or threshold will read it, and what happens when it trips.
- Whether a threshold has already been chosen, and on what data it was calibrated.

### Scope

- Which flows need it: `bm-3m-plus-initial-limit-xp` (B&M Pop 1), `bm-500k-3m-initial-limit-xp`
  (B&M Pop 2), `nonbm-initial-limit-xp` (NBM). Note that the payload class is shared, so a field
  added for one flow is sent on all three whether or not the others use it.
- Deadline, and what it blocks.

### Source

- Where the value comes from today, if anywhere — a model, a vendor, a computation, a report.
- Whether anything already stores it.

## The four questions that decide the cost

Include these explicitly. Each targets a cost that is cheap to surface now and expensive to discover
after an engineer has started. Skipping one of them is the most common source of rework on this kind
of request. Render them in the output as a numbered list, each followed by its answer or `Unknown`
— never collapsed into prose.

1. **Is the value persisted anywhere the backend can query at trigger time?** If it is only emitted
   to analytics, there is nothing to read and the value has to be recomputed on demand — which is
   most of the work.
2. **If it has to be recomputed, will it match the value the threshold was calibrated on?** A score
   recomputed later can differ from the one measured in analysis, because inputs available at
   sign-up may not be available in a background job.
3. **Does computing it write anything?** Re-running a scoring pipeline can persist rows as a side
   effect, which other consumers may then read.
4. **Is the value valid for every flow that will receive it?** A model trained on one population
   still emits a confident number for another. Emission is not calibration.

## Output

A single request an engineer can pick up, containing: what the field is, what decision it feeds,
which flows, the deadline, any known source, and the four questions above with whatever answers are
known. Say plainly which answers are unknown.

State explicitly that the field's **type and nullability are deliberately unspecified**, because
they depend on how the value gets sourced, and that the Taktile schema must not be updated until
that is settled.

Use this skeleton so every request reads the same way:

```markdown
## Field request: <field name>

**What it represents:** …
**Decision it feeds:** …
**Flows:** …
**Deadline / what it blocks:** …
**Known source:** …

### Sourcing questions

<!-- each answer on its own line, or `Unknown` — never folded into prose -->

1. Is the value persisted anywhere the backend can query at trigger time? …
2. If it has to be recomputed, will it match the value the threshold was calibrated on? …
3. Does computing it write anything as a side effect? …
4. Is the value valid for every flow that will receive it? …

**Note:** type and nullability are deliberately unspecified — they depend on how the value is
sourced. Do not update the Taktile schema until that is settled.
```

Output the finished request as a fenced markdown block in the conversation so the caller can copy it
and post it themselves. Do not open a PR, file an issue, send a message, or write anything to disk —
the request exists only in this conversation.
