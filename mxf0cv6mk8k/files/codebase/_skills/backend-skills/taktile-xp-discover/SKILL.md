---
name: taktile-xp-discover
description: Read-only check of a Taktile XP idea (plain language, or a section of an XP doc) against what already exists. Returns a 🟢 reuse / 🟡 small extension / 🔴 new classification for each part of the XP doc's Approach at a glance — who's included, when they're sent to Taktile, what Taktile receives, what happens after Taktile decides (outcomes and storage), data in Snowflake, rollout & monitoring — plus the most similar live XP for context, overlap with live XPs, and the data still missing. Manual invocation only, or when the taktile-xp router or taktile-xp-draft-doc hands off to it.
disable-model-invocation: true
metadata:
  id: 28630c8d-c209-408f-8d3d-530e4b67f10b
  version: 6
  product_area: NET_TERMS
---

# Discover: what exists vs what would be new

## Constraints

Manual invocation only. Run this skill when a human names it, when the `taktile-xp` router hands off
after the human confirmed the route, or as a step of `taktile-xp-draft-doc`.

READ-ONLY. MUST NOT edit any file, Notion page, setting or PR. MUST NOT create a Notion page. The
output exists only in this conversation (or is passed back to `taktile-xp-draft-doc`).

MUST NOT classify a component 🟢 or 🟡 without naming the existing catalog entry or code symbol it
reuses. "Probably exists" is 🔴 until shown otherwise.

MUST NOT invent business answers (thresholds, populations, outcome mappings, volumes). Anything the
idea does not state is listed under **Missing**, as `Unknown — <who can answer>`.

MUST NOT ask the person for Kotlin names or file paths. Ask business questions only, and only when an
answer would change a classification.

## Inputs

- An idea in plain language, a pasted requirements doc, a Notion URL, or one section of an XP doc.
- When called by `taktile-xp-draft-doc`: the interview answers gathered so far.

If the input is a Notion URL, fetch it, and read its comments too (`include_all_blocks: true`) —
decisions are often settled in comment threads rather than the body. Note which body statements a
comment overrides.

## Step 1 — Load the catalogs

Read the feature guide `backend/backend-net-terms/.agents/skills/taktile-xps/SKILL.md`, then the
references each component needs (listed in [references/classification-rules.md](references/classification-rules.md)).
Always read `references/xp-registry.md` there.

If a catalog file is missing, use [references/code-fallback.md](references/code-fallback.md) to read
the code instead, and label every classification that relied on code _(from code — no catalog)_.
Never skip a component because its catalog is missing.

## Step 2 — Check the pipeline first

The shared limit-increase pipeline (webhook → fetch → apply, in the catalog's
`storage-and-pipeline.md`) does one thing with a decision: raise a net-terms limit and/or leave an
admin comment, from one USD-cents recommendation. When the XP needs something that pipeline doesn't
do, **What happens after Taktile decides** (the action and its outcome / fetch / apply pipeline) is
🔴, and the report names what is new:

- **new action** — the decision is still a limit recommendation, but the shared jobs need a new
  path (for example a comment on an error, or lowering a limit);
- **new pipeline** — the decision is something else (switch payment terms, block an account,
  confirm IDV, notify, act on orders or a brand), so the shared jobs can't carry it.

Say which it is first. It does not by itself make any other part 🔴: who's included, when they're
sent to Taktile and what Taktile receives can be 🟢 or 🟡 for any XP. Each still gets its own class
in Step 3, and can be 🔴 for its own reason (a new trigger, data nothing can reach at that moment, a
request shape other than the limit-increase request). Data in Snowflake then depends on where the
new pipeline's design stores node outputs; mark it _(provisional)_ until that design exists.

## Step 3 — Classify each part

Split the idea into the six parts below — they are the rows of the XP doc's **Approach at a
glance** table — and classify each with the rules in
[references/classification-rules.md](references/classification-rules.md).
One part often holds several rows or components (four outcomes plus storage under What happens after
Taktile decides; settings plus monitoring under Rollout & monitoring) — classify each, and give the
part the worst of them.

`Who's included · When they're sent to Taktile · What Taktile receives · What happens after Taktile
decides · Data in Snowflake · Rollout & monitoring`

When the input is an existing XP doc, read it by `.agents/skills/taktile-xp/references/xp-doc-contract.md`
(sections by title, blocks, placeholders, approval). If it predates the current template (its section
titles don't match the contract's), say so, classify from its content anyway, and offer to move it
onto the current template with `taktile-xp-draft-doc`.

The overall classification is the worst part: all 🟢 → `Standard`; any 🟡 and no 🔴 →
`Standard + extensions`; any 🔴 → `Needs Eng design`.

## Step 4 — Similar XPs, overlap, missing data

- **Similar live XP:** the registry XP whose trigger timing, population and actions are closest, and
  what it shares with this one — useful context for the approach, not a template this XP is based
  on. Say "None close" when nothing is.
- **Overlap with live XPs:** shared population, a retailer who could enter two flows close together,
  shared settings or kill switch, and any admin-comment hashtag or queue another process reads —
  especially a manual queue or report the trigger already feeds, which would double-handle every
  retailer Taktile decides.
- **Checked:** every fact the idea depends on that you could look up (does a model score exist for
  this country, does the backend store this field at the trigger moment), with the answer and where
  you found it: catalog, code, Snowflake (`snowflake-investigation` skill) or the `datascience` repo
  on GitHub. Never list a checkable fact as a question.
- **Missing:** only the business decisions the idea leaves open and the facts you could not settle,
  grouped by doc section title, each with who can answer (Ops, DS, Sales, Eng). Leave out names (XP
  name, slug, settings) and anything that does not change the build (hypothesis, metrics, shadow
  length, dates). Taktile node names are the exception: Ops names them in the flow, so an output DS
  needs whose node is not named yet goes here as `Unknown — Ops`.

## Step 5 — Report

Use the format in [references/output-format.md](references/output-format.md) exactly. Lead with the
overall classification and the 🔴 parts, in plain language; put symbols and paths in the "For Eng"
column only.

When run standalone, end by offering the next step: "Want me to draft the XP doc from this?" — and on
yes, follow `.agents/skills/taktile-xp-draft-doc/SKILL.md`, passing this result so nothing is asked
twice.
