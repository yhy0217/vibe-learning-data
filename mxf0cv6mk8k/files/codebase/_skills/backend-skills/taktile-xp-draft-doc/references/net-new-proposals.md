# Writing the approach for 🔴 parts

Ops and Eng iterate on these in the doc, by comments and edits, until Eng approves the whole doc. So
each one must be workable without a meeting: one recommended approach, the alternatives you actually
weighed, the trade-offs, and the open questions. List an alternative only when it is a real option;
never invent one to fill the slot, and leave the alternatives out when there are none. Ground every claim in code you read and say where
you could not check. Name classes and methods in **Engineering notes**; in the approach, describe
them in plain words unless a reviewer needs the name in place.

Every approach goes under the section's **Proposed approach** heading, as plain doc content.

## New trigger (When they're sent to Taktile)

Start from the candidate entry in the catalog's `trigger-points.md` if there is one, and answer each
design question it lists. Then research the moment in the code:

1. **Find the write path.** Where does the moment actually happen — the API, service and method that
   persist it? Who calls them (Admin2 endpoint, background job, another service)?
2. **Transaction context.** Is that method inside a database transaction (it takes a write session,
   or runs inside a `transactor.callPrimary` block)? The hook may only **publish a background job**;
   it must never call Taktile inline or block the caller. Say whether the job should be published
   after commit, and what the job does if the row it reads is not visible yet.
3. **Coverage.** List the other code paths that create the same thing without passing through the
   proposed hook. Say which of them matter for this XP and which do not.
4. **Existing machinery.** Look for an event already published for the entity (an entity that
   implements `PublishableEntity`), an existing parser or matcher (e.g. hashtag extraction), or an
   existing hook that already inspects the same data — reuse beats a new seam.
5. **Matching and loops.** Exactly what fires it (exact tag, case, whole-word) and what must _not_:
   the XP's own outcome comments or tags must never re-trigger it.
6. **Volume and re-entry.** Expected triggers per day; what the 24h per-XP de-duplication does to a
   repeated trigger; whether a later trigger after a decision should re-enter.
7. **Dependencies.** Can the hook's module depend on the module that owns the trigger job (check its
   `BUILD.bazel`)? Any Admin2 / front-end, DS, Taktile-flow or settings dependency?

Write it under the section's **Proposed approach** as a short lead paragraph, then bullets:

```markdown
We recommend <one line>.

- **Where it hooks in:** <the step, in plain words> — <why here>
- **Speed and safety:** <inside or outside a transaction; publishes a job after commit; added latency>
- **Coverage:** <paths covered> · not covered: <paths> — <why acceptable or not>
- **What fires it:** <exact rule>; never fires on <the XP's own tags>
- **Volume and repeats:** <n/day>; <dedup behaviour>
- **Depends on:** <module, FE, DS, Taktile>

**Alternatives considered** (only real ones; leave this out when there are none)

- <one line> — pros · cons · why not recommended

**Open questions:** (1) … (2) …
```

Put the class and method names behind each bullet in **Engineering notes**.

## New data source or field nothing can reach (Who's included, What Taktile receives)

Describe what the value is and what decision it feeds, then answer the four cost questions from
`request-taktile-limit-increase-field` (persisted at trigger time? matches the calibrated value if
recomputed? does computing it write anything? valid for every flow that receives it?). Do not state
a JSON type or nullability for it. Offer, in plain words, to write up the full field request for an
engineer; on a yes, follow `request-taktile-limit-increase-field` and paste the result into
**Engineering notes**.

## New action (What happens after Taktile decides)

Mark the outcome row `new` in the outcomes table, describe the business rule in two lines in the
approach, and offer, in plain words, to write up the new-action request
(`taktile-xp-request-new-action`). Do not propose an implementation. If the action changes credit,
payment terms or account status, recommend an Eng office hour before the doc goes to
`Ops/DS/S&O review`.

## New pipeline or storage shape (What happens after Taktile decides)

Say plainly what the shared pipeline does not do for this XP and why (for example, Taktile's
decision is not a limit recommendation). Recommend (a) the closest reshaping onto the
shared pipeline, if one exists, with (b) this XP's own outcome, fetch and apply pipeline, designed
with Eng, as the alternative — or (b) alone when nothing fits. Option (b) names its own stop switch
and monitors: the shared kill switch and log monitors do not cover it, and **Rollout & monitoring**
points to these. Say where it stores node outputs, because **Data in Snowflake** depends on it. A
new pipeline does not by itself make the other parts 🔴; each keeps its own class, which may still
be 🔴 for its own reason. Offer the new-action request as above.
Recommend an Eng office hour only under the rule in **New action**. Storage detail goes in
**Engineering notes**.

## New table or loader (Data in Snowflake)

For each output DS needs that no existing table holds, write the lowest-lift way to land it, and a
real alternative if there is one, each with a rough lift, who builds it (DS outside this repo, or
Eng here) and whether it must be in place before shadow mode starts. Fill the row's **Lift** cell
with the recommended option's lift.

Whenever node outputs are the gap, name one option, as the recommendation or the alternative:
**one generic node-output table** (retailer token, decision id, workflow name, node identifier, raw
output) whose per-flow allow list is the nodes Ops named under **Data in Snowflake**. It does not
exist yet, so it is 🔴. Its rough lift is 3–4 days, to confirm with Eng. It is worth building with
the first XP that needs it, since later XPs would then only add their nodes to the allow list (🟡).
Never describe it as existing or promise a date for it.

```markdown
We recommend <one line>, about <lift>, built by <DS or Eng>; <needed / not needed> before shadow
mode starts.

**Alternative considered:** <one line> — about <lift> · why not recommended
```

Leave out the **Alternative considered** line when there is no real alternative.

## 🟡 parts that touch shared code

Not a full approach, but a sentence on blast radius in the approach, repeated briefly in the part's
**Approach at a glance** discussion points. Cover both kinds of sharing:

- **Other live XPs on the same code path**, and how the change stays limited to this XP (for example
  keyed on the workflow type). Every XP on the shared pipeline sends the same request, so a new
  field on it reaches all of them.
- **Other Taktile flows that send the same object.** A new field whose home is one of the shared IDV
  objects (add-field tier 4) is sent in every Taktile request built from that object, not only this
  XP's. Name the flows that gain it and the module that owns each, from the table in
  the feature guide's `input-fields.md` ("Other Taktile flows that send the same objects"),
  including its note on Faire Pay's separate retailer type.

Check those flows in Taktile with `.agents/skills/taktile-xp/references/live-flow-impact.md`.
Put its table in the part's approach. Add a row under **Open questions & risks** for each flow Ops
must update before go-live, naming the flow and the field. Without the Taktile connector, follow
that file's fallback.
