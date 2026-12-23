---
name: taktile-xp-draft-doc
description: Phase 1 of a Taktile XP. Investigates the request and similar existing XPs, asks UW Ops only the business questions they can answer and the build needs, then creates and fills the XP doc as a row in the Notion "Taktile XP Requests" database — the 🙋 boxes with Ops' answers, every section's proposed approach and tables, the Approach at a glance table, a concrete recommended approach, with any real alternatives, for every 🔴 part, and the Engineering notes. Re-runnable to revise a draft after review comments, or to record a change to an approved or live XP in its change log. Never writes code and never sets Status past "Ops/DS/S&O review". Manual invocation only, or when the taktile-xp router hands off to it.
disable-model-invocation: true
metadata:
  id: 5352decd-1ec6-456c-afa7-c9169b812eb1
  version: 7
  product_area: NET_TERMS
---

# Draft or revise a Taktile XP doc

Read the shared `.agents/skills/taktile-xp/references/xp-doc-contract.md`, then
[references/notion-contract.md](references/notion-contract.md), before the first Notion write. The
steps below are for you; Ops sees only the proposal, the questions and the doc.

## Constraints

Manual invocation only. Run this skill when a human names it, or when the `taktile-xp` router hands
off after the human confirmed the route.

MUST NOT write, edit or stage code, settings or tests. This skill's only output is the Notion doc.

MUST NOT set `Status` to anything other than `Draft` or `Ops/DS/S&O review`, and sets
`Ops/DS/S&O review` only when the Ops DRI says the Ops, DS, & S&O review checklist (under
**Reviews**) is done. MUST NOT touch the `Status` of a doc already past `Ops/DS/S&O review`.
`Eng review` is Ops' move; `Approved` is Eng's.

MUST NOT tick a **Reviews** checkbox, fill the Change log's **Reviewed by** column, or set
`Eng reviewer`. Those belong to the reviewers.

MUST NOT write in a 🙋 box except to enter Ops' answers and the defaults they accepted. MUST NOT
rewrite text Ops typed anywhere in the doc; propose new wording in chat instead.

MUST NOT write anything that reads as addressed to or from Claude: no "Claude's proposal" or
"Claude's notes" labels, no notes to an agent. Everything written is ordinary doc content for Ops and
Eng.

MUST NOT edit the rows inside the "Example rows" toggle. Fill the visible table instead.

MUST NOT invent business answers — thresholds, populations, outcome mappings. Ask Ops, or write
`Unknown — <who can answer>`.

MUST NOT ask Ops for any name (XP name, flow slug, settings, tags, classes, files) except the Taktile
flow's node names, for anything that does not change the build (hypothesis, metrics, shadow length,
target dates, volumes), or for a fact Claude can check. Follow
[references/interview-guide.md](references/interview-guide.md).

MUST NOT mention skills, steps, rounds or modes to Ops, or refer to questions that are not written
out in the same message. Offer a hand-off by what it produces, in plain words ("I can write up the
request for this new action for an engineer — want me to?"), and follow the other skill only on a
yes.

MUST NOT design or build a new backend action. Offer the new-action request
(`taktile-xp-request-new-action`) as above.

MUST NOT create a second doc for the same XP. Search on `XP Name` first.

## Step 0 — Pick the mode

| Mode       | When                                                                 | Go to  |
| ---------- | -------------------------------------------------------------------- | ------ |
| **New**    | No doc yet                                                           | Step 1 |
| **Revise** | A doc in `Draft`, `Ops/DS/S&O review` or `Eng review` needs revising | Step 8 |
| **Change** | A doc in `Approved`, `Building` or `Live` needs any change           | Step 9 |

From `Approved` on, the **Proposed approach** is the agreed design (see the contract's **After
approval**): only change mode edits it, and only after adding the change's Change log row; Eng
re-reviews it through that row's **Reviewed by**. Never run revise mode on a doc at `Approved` or
later. A note that records what was done rather than changing the design goes in Engineering notes
or a Change log row only.

If the Notion connector is not working, follow the fix in
`.agents/skills/taktile-xp/references/prerequisites.md` and **STOP**.

If the doc predates the current template (a section title from the contract is missing, or there is no
**Approach at a glance** table), do not edit it in place or try to support its old layout. Say it
predates the current template and offer to move its content onto a fresh row made from the current
template; on a yes, run new mode with the old doc as the requirements input and link the old doc
from the new one's Engineering notes.

## Step 1 — Investigate

Read the request and any requirements doc Ops pasted or linked, such as an Ops pre-work doc (sizing,
DS buy-in on the population and bucketing), with its comment threads. Then follow
`.agents/skills/taktile-xp-discover/SKILL.md` with that as input and keep its full result. Fill in
everything the first table in [references/interview-guide.md](references/interview-guide.md) lists,
and check every fact the plan depends on. Say nothing to Ops yet beyond one line such as "Let me
look at what already exists for this."

## Step 2 — Ask what only Ops knows

Ask the questions the interview guide allows, numbered and written out in full, a few per message.
Share the facts you checked alongside them. Once the answers are in, tell Ops the overall
classification in plain words ("This is mostly reuse; one part is new and worth designing with an
engineer: …").

If the XP needs a new action or a new pipeline, say that this makes what happens after Taktile
decides new, and that it does not by itself make the other parts new; then give each part its own
class, including any other part that is new for its own reason. If any 🔴 part is a **new backend
action that changes credit, payment terms or account status**, recommend an Eng office hour before
the doc is finished. Don't suggest one just because the XP is not a limit increase.

Wait for Ops' answers. Apply them, re-check anything they change, and ask a follow-up only if an
answer opens a new question that passes the interview guide's test.

## Step 3 — Create the row

Search the data source on `XP Name`; if a row exists, switch to revise mode. Otherwise create the row
from the **New Taktile XP** template and set the properties exactly as
[references/notion-contract.md](references/notion-contract.md) describes. Wait until the template
body is present before editing it.

## Step 4 — Fill the sections

Fill each section with targeted edits, following [references/doc-sections.md](references/doc-sections.md)
and finding sections by heading title. 🙋 boxes get Ops' answers and the defaults they accepted, in
plain words. Tables get real rows in place of the `e.g.` and `…` rows. Each **Proposed approach**
gets plain paragraphs in place of the italic prompt. Leave an optional 🙋 item blank rather than
inventing a value.

Two parts you always work out yourself. **Data in Snowflake**: for each output DS needs, by the node
name Ops gave, say where it lands. **Rollout & monitoring**: the ramp, the staging cases with what
each should show, monitoring and who it alerts, and how to switch it off. Never ask Ops for a ramp
plan or test cases; its 🙋 box holds only Ops' answer to the one optional rollout question.

## Step 5 — Write the approach for every 🔴 part

For each 🔴 part, write a concrete recommended approach, then any real alternatives considered and
why they were not chosen (none is fine; never invent one), into that section's **Proposed approach**, using
[references/net-new-proposals.md](references/net-new-proposals.md). Ops and Eng iterate on it there
in comments and edits. A trigger approach always covers hook location, latency and transaction risk,
volume and re-entry, and dependencies.

If a 🔴 part is a **new action** or **new pipeline**, mark its outcome row `new` in the outcomes
table, describe the business rule in the approach, then offer, in plain words, to write up the
new-action request for an engineer. On a yes, follow `taktile-xp-request-new-action` and link its
page from that section's approach.

## Step 6 — Summary, open questions, Engineering notes

Under **Summary**, write the TL;DR and fill **Approach at a glance** from the discover table: one row
per part, with the approach in a sentence, the **Reuse** class and the discussion points. Set the
`Overall classification` property to the worst row. Fill **Open questions & risks** with every
`Unknown`, overlap and risk, and the **Engineering notes** toggle with the For-Eng detail (catalog
entries matched, code symbols, setting names, storage, similar XPs worth reading, questions for an
engineer). Then re-fetch the page and check: all ten section titles and the Engineering notes toggle
are present, no placeholder is left in a block you filled, the Example rows toggle is untouched, and
the `Overall classification` property equals the worst **Reuse** cell.

## Step 7 — Hand back to Ops

Give Ops: the doc URL; the overall classification in one sentence; the `Unknown`s they need to chase
and from whom; and the next step — "Check your 🙋 boxes, then work through the Ops, DS, & S&O review
checklist under Reviews with your DS and S&O partners. Rollout & monitoring is Eng's to review; just
add anything we should know in its 🙋 box. When all three of you have signed off, tell me and I'll
set Status to Ops/DS/S&O review, or set it yourself." Do not set `Ops/DS/S&O review` unprompted.

## Step 8 — Revise mode (Draft, Ops/DS/S&O review or Eng review only)

Fetch the doc and its comments (all blocks, unresolved only), then follow
[references/revise-and-change.md](references/revise-and-change.md): classify each thread, make the
smallest edit for each change request, re-run discover only for parts whose meaning changed, and
update **Approach at a glance** and `Overall classification` if a class moved. Never overwrite Ops'
wording without asking. Do not reply to or resolve comments — list in chat which threads you
addressed so their authors can resolve them.

## Step 9 — Change mode (Approved, Building or Live)

Follow [references/revise-and-change.md](references/revise-and-change.md): add a Change log row dated
today **first**, then update only the sections the change touches, classify the change on its own,
and tell Ops whether it needs Eng to work through it again (any 🔴) or can be built once Eng fills
**Reviewed by**. Leave `Status` as it is.
