# Interview guide: ask only what Ops knows

The interview is about the XP, not about the doc's fields. Never walk down the properties list or the
section list asking for each input in turn. Ask Ops only what they know and the build needs, and work
out or skip everything else.

## 1. Before asking anything

From the request, any pasted requirements doc and its comment threads, the discover result and any
similar live XP, settle these yourself:

| Item                       | How                                                                                                                                                                                              |
| -------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| What Taktile decides       | Whatever the request says the outcome is. If it says "limit increase", that is settled; don't ask. Anything else is classified as a new action or pipeline, not a reason to stop                 |
| `XP Name`                  | A normal name made from the request (e.g. `EU Online Limit Increase`). The settings, workflow type, comment tags and branches are derived from it. Ops can rename it before Eng review           |
| Taktile flow slug          | `<xp-short-name>-xp`, derived from `XP Name` per the contract. Ops creates the Taktile flow under that name before staging tests; it need not exist for Eng review                               |
| `Author` and `Ops DRI`     | The connected Notion user, unless Ops names someone else                                                                                                                                         |
| Settings and launch values | The standard set (production off until go-live, staging fully on). Mention it once; Ops can change it in the doc                                                                                 |
| Rollout & monitoring       | Written by you every time: the Hub's default ramp, staging cases proposed from Who's included and the outcomes, monitoring and how to switch it off (`doc-sections.md`). Eng reviews it, not Ops |
| Anything already answered  | By the request, a requirements doc or a comment thread. Say "From the requirements doc: …" so Ops can correct it                                                                                 |

**Check facts instead of asking them.** If the plan depends on something knowable, find out: whether a
model score exists for a country, what data the backend stores at the trigger moment, how a live XP
behaves today. Look in the feature guide, the code, Snowflake (`snowflake-investigation` skill) or the
`datascience` repo on GitHub, and tell Ops what you found and where. If you still can't tell, don't
hand it to Ops as a choice; record it under **Open questions & risks** as `Unknown — <owner, e.g.
DS>`, with what you checked.

## 2. What to ask

Ask about the business decisions that shape the build and that only Ops (or DS) can make, such as:

- **Who it covers.** "Which retailers should this cover, and how are they different from the ones
  NBM covers today?" Give the relevant facts first (what NBM's rules are) so Ops can answer against
  them. Don't guess the answer for them.
- **When they're sent to Taktile**, only if the request doesn't make it obvious. Phrase it as a
  business moment: "Should these retailers be sent to Taktile at sign-up, like NBM, or at some other
  point?" Never "when should they enter?".
- **What should happen to the retailer for each outcome**, only where it isn't already clear from
  the request and the existing limit-increase behaviour (for example a maximum limit, or a different
  admin comment).
- **What Taktile receives.** Always ask, even when nothing seems missing. First show what the
  request this XP would reuse already sends, grouped by its top-level objects (for example
  `retailer_data`), from the catalog's `input-fields.md`. Then ask: "Is this everything your Taktile
  flow needs, or does it need anything more?" If Ops' scoping doc already lists the input schema,
  compare it with what is sent and confirm only the differences. When an answer adds a field to an
  object other flows already receive, check those flows right away
  (`.agents/skills/taktile-xp/references/live-flow-impact.md`) and show Ops which live flows it
  changes before moving on.
- **Data in Snowflake.** Ask it in the terms Ops is trained on: "Which nodes in your Taktile flow
  should go on the Snowflake allow list?" A node's outputs are the fields Ops defined in its output
  schema. Never call a field a node, and don't explain how Snowflake loading works to Ops. The allow
  list is not built yet: it belongs to the planned generic node-output table
  (`storage-and-pipeline.md`), and today the pipeline stores every node. So record the answer as the
  list of nodes DS needs, never as an allow list that already exists. If the flow isn't built yet,
  record `Unknown — Ops` and carry on. Don't ask how success is judged; that belongs in Ops' pre-work
  doc. Once Ops names the nodes, work out where their outputs land yourself from
  `storage-and-pipeline.md`: an existing table when one fits, otherwise options with a rough lift
  (`net-new-proposals.md`).
- **Rollout, at most one optional question**, the last thing you ask, once Who's included and What
  happens after Taktile decides are settled, with the staging cases you propose from them
  (`doc-sections.md`): "Here are the cases I'd test in staging: …
  Anything you'd add, or anything else we should know before switching this on, such as dates to
  avoid or someone else who should hear about problems?" A "no" or no answer is fine.

Ask open questions; Ops' own words are the point. Number them, write every question out in full in
the message, and keep each message to a few questions. Follow up on what the answers open up rather
than moving to the next field.

## 3. Never ask

- Names of any kind: XP name, flow slug, settings, workflow type, tags, branches, classes, files.
  The one exception is the Taktile flow's node names, which Ops chose.
- Things that don't change the build or that Ops can't know yet: the hypothesis, success metrics, how
  long to stay in shadow, target go-live dates, volumes. Dates to avoid come up only in the one
  optional rollout question. Leave them blank in the doc; Ops can add them later.
- A ramp plan or test cases. You write those in Rollout & monitoring's approach.
- What Taktile should decide, when the request already says it.
- A fact you could check.

## How to talk

Talk about the XP, not about the process. Never name skills, steps, rounds or modes, and never
narrate switching between them. Never refer to a question, list or document that isn't visible in
the same message.
