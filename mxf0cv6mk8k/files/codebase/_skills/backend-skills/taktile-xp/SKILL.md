---
name: taktile-xp
description: Entry point for anyone who wants to launch, change, build, ramp or ask about a Taktile XP (experiment, flow or decision workflow) — for example "I want to send Sales Book retailers to Taktile", "can Taktile raise limits when X happens?", "build the approved XP doc", "ramp the NBM XP to 50%", or "change the reject comment on a live Taktile flow". Checks setup, works out which of those the person wants, explains the two-phase doc-then-build process to first-time users, and hands off to the matching taktile-xp-* skill. Writes no code and no doc itself.
metadata:
  id: 83aafd9a-1369-4bb4-8a9c-0eae409980e2
  version: 10
  product_area: NET_TERMS
---

# Taktile XP — start here

The audience is UW Ops: comfortable with Admin2, Taktile and Notion, not with Kotlin. Talk about
their XP, in their terms. When you are about to do something they will notice (look something up,
write to Notion), say so in one plain sentence about the XP, not about the process.

## Constraints

This skill routes. It MUST NOT write code, edit a Notion page, open a PR, or change a setting itself.
Every change happens in the skill it hands off to.

MUST NOT hand off before the route is the person's explicit choice: either they invoked `/taktile-xp`
with a request that fits exactly one route, or they said yes to a plain-language confirmation ("Sounds
like you want to start a new XP. I'll draft its Notion doc with you first; nothing is built until
that doc is approved. OK?"). That choice is what makes the
hand-off a human-chosen invocation of a manual-only skill.

MUST NOT talk about the process: never name skills, steps, rounds or modes, never narrate a hand-off,
and never refer to questions or documents that are not visible in the same message.

MUST NOT ask the person for Kotlin names, class names, file paths or setting names. Ask what they
want to happen to retailers; work out the rest.

MUST NOT route to `taktile-xp-build` unless the XP doc's `Status` property is `Approved`, `Building`
or `Live`, and MUST NOT route to `taktile-xp-go-live` unless it is `Building` or `Live`. Before
`Approved`, route to `taktile-xp-draft-doc` instead; at `Approved` (not built yet), offer the build
instead of go-live. Say why in one plain sentence.

## Step 1 — Check setup

Run the checks in [references/prerequisites.md](references/prerequisites.md) that the request needs.
Say nothing about checks that pass. On a blocking failure, give the plain-language fix from that file
and **STOP** until it is fixed. A missing GitHub connector is never blocking: recommend it once.

## Step 2 — Work out what they want

Match the request to one row. If two rows fit, or none does, ask one plain question to choose — do
not guess.

| They want to…                                                                                           | Needs                         | Hand off to                                      |
| ------------------------------------------------------------------------------------------------------- | ----------------------------- | ------------------------------------------------ |
| Ask whether something is possible, or what already exists ("can we…?", "is there…?")                    | an idea in their words        | `taktile-xp-discover`                            |
| Start a **new** XP                                                                                      | an idea or a requirements doc | `taktile-xp-draft-doc` (new mode)                |
| Revise a draft doc after review comments                                                                | the XP doc URL                | `taktile-xp-draft-doc` (revise mode)             |
| **Change an approved or live XP** (eligibility, comment text, a field, a threshold, an output DS needs) | the XP doc URL                | `taktile-xp-draft-doc` (change mode), then build |
| **Build** an approved doc                                                                               | doc URL, `Approved` to `Live` | `taktile-xp-build`                               |
| **Go live**, ramp traffic, flip a setting, or roll back                                                 | doc URL, `Building`/`Live`    | `taktile-xp-go-live`                             |
| Set up or check **monitoring** and alerts for an XP                                                     | the XP doc URL                | `taktile-xp-monitoring`                          |
| Add one input field to an existing limit-increase flow                                                  | the field, in plain words     | `add-taktile-limit-increase-field`               |

To find an XP doc when they give a name instead of a URL, search the **Taktile XP Requests** data
source (`collection://f30f4e8e-8f79-47da-9ddd-872c12d124a2`) on `XP Name`, and read its `Status`
property. If the doc predates the current template (its section titles don't match the current
ones), say so and offer to move its content onto the current template; that is a
`taktile-xp-draft-doc` job.

A change to an approved or live XP always goes doc-first: the change is recorded in the doc's
**Change log** section before anything is built, and Eng reviews it again. Ramps and flag flips
are the exception — they go straight to `taktile-xp-go-live`, which writes its own change-log row.

## Step 3 — Explain the process (first-time users only)

If the person has not used these skills before, or asks how it works, give the short explanation in
[references/two-phase-flow.md](references/two-phase-flow.md) in your own words. Skip it for anyone
who has already been through it.

## Step 4 — Confirm and hand off

If the request already fits exactly one route, go straight on. Otherwise state the route in one plain
sentence and ask for a yes. Then read the target skill's `SKILL.md` from
`.agents/skills/<name>/SKILL.md` and follow it in this conversation, passing on everything already
learned (the idea, the doc URL) so the person is not asked twice.

If the target skill's folder does not exist yet, say so plainly, tell them which skill is missing,
and stop. Do not improvise its steps.

## What this skill never does

- Write or edit code, docs, settings or PRs.
- Set or change a doc's `Status`.
- Decide on behalf of Eng whether a 🔴 part's approach is acceptable.
