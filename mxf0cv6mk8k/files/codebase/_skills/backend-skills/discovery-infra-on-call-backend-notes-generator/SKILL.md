---
name: discovery-infra-on-call-backend-notes-generator
description: >
  Fill in the Discovery Infra & Enablement (DI&E) on-call weekly notes in Notion and DM the primary for review.
  Use for "discovery infra oncall report", "DI&E oncall notes", "fill out the on-call week", or rotation wrap-up.
metadata:
  id: 14e1558e-f19a-4b8d-8fbf-7a9db45de346
  version: 2
  product_area: DISCOVERY
---

# Discovery Infra & Enablement On-Call Backend Notes Generator

No required inputs; a caller may optionally give an explicit rotation window. Each run:

1. Finds (or creates) the `Week of [date] - [primary on-call]` toggle for the most
   recently completed rotation in the **Weekly Notes** section of the
   [DI&E On-Call Notes](https://app.notion.com/p/faire/DI-E-On-Call-Notes-c2c0c80a27bb42dcb6173e5d061740c8)
   page and fills in every empty field, written the way an on-caller would.
2. DMs the primary on-call a link to that entry so they can review and edit it
   before the weekly meeting.
3. Posts a short run-status update to `#pod-discovery-infra-internal`, on every run.

Structure and formatting specs live in [references/report.md](references/report.md).

## When to Use This Skill

- Someone asks to generate, draft, or fill in the DI&E on-call week notes, for
  example "generate the discovery infra on-call notes", "fill out the on-call week",
  "summarize last week's on-call", "DI&E oncall report", or "wrap up the
  discovery infra rotation"
- An automation triggers this skill after the Monday 9am ET handoff (schedule it at
  or after 9am ET, e.g. 10am; an earlier run would resolve to the wrong week)

Do **not** use it for a non-DI&E rotation (including the Discovery on-call, which has
its own skill) or for a live incident postmortem (use the appropriate RCA skill).

## Resolved Values

| Value            | How to obtain                                                                                                                                                                                                                         |
| ---------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `rotation_end`   | The most recent Monday 09:00 America/New_York (ET) at or before now. This is the handoff: the PagerDuty primary only swaps at 9am Monday                                                                                              |
| `rotation_start` | `rotation_end` minus 7 days (the previous Monday 09:00 ET). The window is `[rotation_start, rotation_end)`                                                                                                                            |
| `primary`        | Engineer holding primary on PagerDuty schedule [PVJWQEI](https://faire.pagerduty.com/schedules/PVJWQEI) just before `rotation_end` (Sunday 23:59 ET), i.e. the outgoing primary who owns the week                                     |
| `secondary`      | Engineer on PagerDuty schedule [P7JB0YV](https://faire.pagerduty.com/schedules/P7JB0YV) during the rotation (plus anyone covering a mid-week handoff)                                                                                 |
| `shadow`         | Anyone on PagerDuty schedule [PZ1UWXT](https://faire.pagerduty.com/schedules/PZ1UWXT) during the rotation. Named in the status post when present; never DM'd, and does not count as the primary or secondary for incident involvement |

Pages and escalations route through escalation policy
[P19D1Y2](https://faire.pagerduty.com/escalation_policies/P19D1Y2); use it to tell which
alerts belong to this rotation.

Pages before 9am Monday belong to the previous week's primary, so the window runs
Monday 09:00 to Monday 09:00, not Monday 00:00 to Sunday 23:59. The week's header date
is the Monday date of `rotation_start`. If the caller explicitly asks for another
window, accept it and echo the resolved window back.

All boundaries are **America/New_York (ET)**. Data sources return UTC; convert with a
proper America/New_York timezone conversion so daylight saving is handled (do not
hand-apply a fixed offset). **After-hours** means 17:00–09:00 ET on weekdays plus all
day Saturday and Sunday, which matches the Notion template ("5pm - 9am ET", weekends
included even where the header does not say so).

## Required MCP Servers

Verify each at the start of every run (Step 0).

| MCP server               | Used for                                                                    | If unavailable                                                                                                                                                                                      |
| ------------------------ | --------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Slack**                | Reading alert/incident channels, resolving users, sending the DM and status | **Hard requirement.** Abort loudly and surface the error; never fail silently.                                                                                                                      |
| **Notion**               | Reading and editing the page                                                | Degrade: skip the Notion read in Step 1 and the write in Step 4; the Step 5 DM carries the rendered entry text and no Notion link; the status post says `(Notion unavailable — entry not written)`. |
| **PagerDuty** (optional) | Primary/secondary/shadow and page urgency                                   | Degrade: take on-call names from Slack handoff messages and note it.                                                                                                                                |
| **Datadog** (optional)   | Alert/monitor context, root-cause evidence, monitor changes                 | Degrade: rely on Slack threads and note it.                                                                                                                                                         |

A server is unavailable if its status is `needsAuth`, `error`, `loading`, or a call
fails with a connection/authorization error. If status is inconclusive, make one
cheap read call.

## Definitions

| Term                      | Meaning                                                                                                                                                                                                                                                                                                                                                                                                                                                        |
| ------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Page                      | Any PagerDuty alert with `urgency != low`                                                                                                                                                                                                                                                                                                                                                                                                                      |
| After-hours page          | A page that triggered 17:00–09:00 ET on a weekday (wrapping midnight), or at any time on Saturday or Sunday                                                                                                                                                                                                                                                                                                                                                    |
| Non-actionable page       | Neither the primary nor the secondary on-call took a corrective action (scale-up, rollback, config or setting change, PR, traffic block). It does not matter whether it self-recovered, an integration resolved it, or someone else handled it, or whether it had user impact (that goes in "Worth alerting on"). A bare ack, or an investigation that finds nothing to do, means no action was taken, so the page is non-actionable. Duration does not matter |
| Actionable page           | The primary or secondary on-call took a corrective action (fix, rollback, scale, config or setting change, PR, blocking traffic). Only if nothing in the thread or alert history shows whether either of them acted at all, treat it as actionable and flag it in the review notes                                                                                                                                                                             |
| In-scope incident         | A Discovery pillar incident that happened in the window (whoever handled it), or any incident where the primary or secondary on-call was involved (Step 2)                                                                                                                                                                                                                                                                                                     |
| Discovery pillar incident | Incident on a surface DI&E owns (search, search indexing, inference, and the infrastructure they run on such as Elasticsearch, Laika and the ScyllaDB feature store), or where DI&E is leading the effort to close. Layout/Inspire is **not** DI&E-owned                                                                                                                                                                                                       |

## Data Sources

1. **Notion page** — DI&E On-Call Notes, page ID `c2c0c80a27bb42dcb6173e5d061740c8`. Fetch it for the existing weeks; the page is large, so locate the Weekly Notes toggles rather than reading everything. The **Alert Tracker** table above Weekly Notes is read-only context (temporary threshold changes and mutes); never edit it.
2. **Slack** — read everything in the rotation window:
   - `#incidents` (`C03R1LUFK0R`, SEV-0/1 announcements) and `#eng-escalations` (SEV-2s) — supplemental only; neither lists every incident. The primary incident list comes from channel search (Step 2).
   - `#pod-discovery-infra-oncall-alerts` (`C0BLXK4AJUE`) — PagerDuty alert feed; classify pages from bot messages and reply threads.
   - `#pod-discovery-infra-internal` (`C08HWHQ7YG7`, private) — discussion, root-cause context, handoff post, and the status post destination.
3. **PagerDuty** schedules `PVJWQEI` (primary), `P7JB0YV` (secondary), `PZ1UWXT` (shadow), for on-call and urgency.
4. **Datadog** — monitor/alert context and evidence for root causes.
5. **Past weeks on the Notion page** — the style reference. Match the most recent filled-out weeks.

Never fabricate. A field that cannot be filled from the sources gets `Unknown`.

## Workflow

### Step 0: Preflight

Check the MCP servers above. Slack unavailable → abort loudly. Others degrade. Carry
`run_status` (`SUCCESS`, `PARTIAL`, or `FAILED`) through the run for Step 6.

### Step 1: Resolve window, on-call, and the Notion entry

1. Compute `rotation_start`/`rotation_end`; resolve `primary`, `secondary` and `shadow`.
   If primary cannot be resolved unambiguously, set `dm_recipient_unresolved`
   (skips the DM, never guesses).
2. Fetch the Notion page and read only the first 4 toggle headers directly under the
   `# Weekly Notes` heading (weeks are newest first; the extra headroom covers a
   current or future week the incoming on-call added above the target). Select the
   target by date alone, never by position: parse each header's date into a calendar
   date, from the date mention (`start="YYYY-MM-DD"` in the `<mention-date>`/`<date>`
   tag) or, if there is no tag, from display text such as `Oct 13, 2026`, and compare it
   to the Monday date of `rotation_start`. Do not scan the rest of the page. If the first
   toggle under the heading is not a `Week of` header, the page was restructured: set
   `run_status` to `PARTIAL`, skip Step 4 and any further page reads rather than
   searching elsewhere, continue with Steps 2–3 to build the entry content, and follow the
   degraded path in Step 5.
   - **Exists** (one of the first 4 headers matches) → fill it in place (Step 4).
   - **Missing** (none of the first 4 match) → create it (Step 4) with the structure in
     the reference file, placed so the weeks stay newest first: directly above the first
     scanned toggle whose date is older than the target; or, if the section has no
     toggles yet, directly under the section's "Add week" button. If every scanned
     toggle is newer than the target and more toggles follow, do not guess a position: set
     `run_status` to `PARTIAL`, skip Step 4, continue with Steps 2–3, and follow the
     degraded path in Step 5.
   - **Notion unavailable** → skip this fetch and Step 4, continue with Steps 2–3 to
     build the entry content, and follow the degraded path in Step 5.
3. Resolve the primary's Notion user (`notion-get-users`) for the header mention
   (skip if Notion is unavailable).

### Step 2: Identify incidents

**Discover.** `#incidents` only shows incidents that someone wrote a resolution summary
for (a dry run found 2 of ~8 there), so it is **not** a complete list. Use channel search
as the primary source (`#incidents` carries SEV-0/1 announcements and `#eng-escalations`
carries SEV-2s, but neither is complete): run `slack_search_channels` once per calendar
day the window touches (8 days, since it spans Monday 09:00 to Monday 09:00) with keyword
`incident-YYYYMMDD` (public and private, page through all cursors), so a window that
crosses a month boundary is covered. Channel names look like
`incident-20261026-search-latency-increased-due-to-increased-traffic`; match `incident-(\d{8})` and keep a
channel when its date is inside the window (for the two boundary days, check the
declaration time against 09:00 ET). Also keep the `#incidents` and `#eng-escalations`
posts, and cross-check with the Rootly "incident started" posts in
`#pod-discovery-infra-oncall-alerts`.

**Classify.** An incident is **in scope** if it is a Discovery pillar incident (see Definitions)
that happened in the window, whoever handled it, or if the primary or secondary on-call
was involved. An on-call engineer is "involved" if, in the window, they were paged for
it, posted in the incident channel, held a Rootly role, commented in
`#pod-discovery-infra-internal` / `#pod-discovery-infra-oncall-alerts`, or were pulled in by an
`@mention` followed by a substantive reply. Only in-scope incidents go in the entry.
If the on-call was not involved, still list the incident and name who led the response.
If evidence of involvement is a lone "ack" with no follow-up, still include it and say
so in the root-cause/resolution line.

**For each in-scope incident** capture:

- Channel name and link
- `Discovery pillar incident`: `Yes (<area>)` or `No (<owning team/area>)`. `Yes` if
  the surface is DI&E-owned or DI&E is leading the close. Mixed evidence → `No`
  naming the owner, and mention co-ownership if DI&E is involved (for example
  `Yes (shared with MLP)`)
- Severity (from channel topic or Rootly; note any downgrade)
- Root cause — specific and causal, from the incident channel / postmortem
- Resolution — what fixed it, plus filed follow-ups with ticket links

### Step 3: Classify pages

Read all PagerDuty bot messages in `#pod-discovery-infra-oncall-alerts` for the window.
Skip `Urgency: Low`. Convert fire time to ET and keep after-hours pages.
Also keep daytime pages (09:00–17:00 ET weekdays) for the `Daytime Pages Summary`. From each
thread determine time to resolve, who resolved it (integration vs human), whether the
on-call changed anything, and whether there was real user impact (check parent request
status, error rate and the CUJ dashboard, not just the alert). Classify per Definitions.
Non-actionable pages still get "Root cause", "Resolution" (no action by the on-call;
say who or what resolved it) and "Worth alerting on" lines.

**Group by alert name.** One entry per distinct alert with day/time window and
count, e.g. `(Fri 9–10:45pm, 4x)`. The header counts
`After-hours actionable pages #` and `non-actionable pages #` are absolute totals of
individual pages, not groups or unique alerts: one alert that paged 12 times counts as 12. Grouping only shortens the list. An alert covered by an incident should reference that
incident channel in its resolution.

For every page entry, state: **why it paged** (root cause), **what the on-call did**
(or who or what resolved it), and **whether it was worth alerting on**
(real user impact vs noise; if noise, name the fix: tune, retag, regroup, or reroute to
the owning team). Judge "worth alerting" from impact evidence (error rates, parent
request status, CUJ dashboard), not from the alert's own severity.

**Daytime pages.** Also list pages that fired 09:00–17:00 ET on weekdays in the
`Daytime Pages Summary` (see the reference file). They do not change the after-hours
counts.

**Recurring incidents.** When a pattern pages again (e.g. latency after the nightly
kNN index cutover), say so in its Root cause line with the evidence for the shared
trigger, linking an earlier page from `#pod-discovery-infra-oncall-alerts` if found.
Label unproven causes as hypotheses. In its Resolution line, name a prevention step
with a measurable check. Base it on current capacity: do not suggest pre-warming or
holding both index generations unless sizing shows both fit in RAM.

Use Datadog for root causes the Slack thread doesn't give, and for any monitor
change made this week (feeds "Improvements made"). Temporary threshold changes and
mutes the on-call made this week also belong there, including ones for pages outside
after-hours (prefix those with `(non after-hour but)`), noting that they must be
restored.

### Step 4: Write the Notion entry

Fill the toggle structure from [references/report.md](references/report.md).

**Never overwrite human-authored content.** For each field, decide:

- **Empty or template placeholder** → fill it. Placeholders are: blank values, the
  literal template text (`#incident-channel`, `Alert name`, `[Yes/No]`), and the
  template's default counts (`SEV0/1 Incidents #: 1`, `SEV2 Incidents #: 0`) **when
  the sections below are still untouched placeholders**.
- **Contains anything else** (a real incident, a different count, free text) → leave
  it exactly as is, and add your content around it (e.g. incidents the on-caller
  has not listed yet). Do not reword, reorder, or delete the on-caller's entries.
- If a human-entered count disagrees with what you computed, keep theirs and
  mention the discrepancy in the DM.

Replace placeholder rows rather than leaving them next to real content. Remove
template sections that have no content only if they are still pure placeholders
(for "Improvements made", write `None this week` rather than deleting).

Use `notion-update-page` with targeted `update_content` edits scoped to this week's
toggle. Copy the exact formatting of the text the fetch just returned into `old_str`:
the fetch output has been seen in two shapes (tab-indented `<details>`/`<summary>`, and
`<toggle>` with two-space indentation, `<date>`, `<mention>` and `<code>` tags), and an
`old_str` in the other shape returns `no_match`. **Every `old_str` must include text unique to this week** (the header line with
the Monday date mention, or a line you just wrote). Never use template placeholder text
alone as `old_str`: older weeks still hold identical blank placeholders, and a
placeholder-only match will silently overwrite the wrong week. If any edit returns a
`no_match` warning, stop, re-fetch, and re-plan; do not retry with a looser match. After
writing, re-fetch and diff against the pre-edit page: only this week's toggle may differ,
and nothing may be removed.

To create a missing week, use the same rule: copy the opening of the first toggle whose
date is older than the target (Step 1) exactly as the fetch returned it (its opening tag
plus its `Week of ...` header line, which includes that week's unique Monday date) as
`old_str`, and send `new_str` as the complete new toggle in that same shape, followed by
that same copied opening. This keeps the weeks newest first even when the current week's
toggle already exists above the target. If the section has no toggles yet, use the
section's "Add week" button block (unique to Weekly Notes) as `old_str` and append the new
toggle after it. The new toggle's
header carries a date mention for the Monday date and a user mention for the primary. Do
not retype the opening from memory or from this document; the escaping (for example
`\[`) and tags differ between shapes. If the insert returns `no_match`, do not retry:
set `run_status` to `PARTIAL`, finish Steps 2–3 if not already done, and follow the
degraded path in Step 5.

Style: terse, causal, written like the existing weeks. Each field is one sentence, two
at most (about 40 words): lead with the cause, link instead of explaining, and skip
timelines, per-minute numbers and who-said-what. Link incident channels
(`slackChannel://`), alert threads (`slackMessage://`), and tickets, using the exact
link formats in the reference file. No marketing language, no hedging filler.

### Step 5: DM the primary on-call

If `dm_recipient_unresolved` is set, send no DM in any variant below (normal or
degraded) and say so in Step 6. If the DM cannot be sent, skip it and say so in Step 6.
Never DM anyone else.

Otherwise, send a Slack **direct message** to the primary. If the Step 4 write succeeded
and the page diff verified it, use the "notes are ready" template in the reference file:
link to the page and name the week's toggle, the headline counts, any discrepancies or
low-confidence calls to double check, and the ask to review and edit before the weekly
meeting.

If the Notion write did not fully succeed, set `run_status` to `PARTIAL` and send one of
two variants, depending on whether any Step 4 edit was applied before the run stopped:

- **Nothing was written** (Notion unavailable, the Weekly Notes section was
  restructured, or the first edit returned `no_match`):
  send the DM without a Notion link, say the entry was not written, and include the fully
  rendered entry text so the primary can paste it manually.
- **Partially written** (an earlier edit applied, then a later one returned `no_match` or
  the page diff failed): link the page and name the week's toggle, say it may be incomplete, and do **not**
  tell the primary to paste the whole entry. Tell them to review the toggle and only paste
  the missing parts, and include the rendered entry text as reference. Use the matching
  template in the reference file for each variant.

### Step 6: Post the run-status update

Always run last, on success, partial and handled failure. Post a **channel message** to
`#pod-discovery-infra-internal` (`C08HWHQ7YG7`) using the status template. It contains
status, counts, the Notion link and the DM outcome, never the report. If this post
itself fails, surface that loudly. The only run that skips it is a Step 0 Slack abort.

## Invariants

- Slack is verified in Step 0; if unavailable the run aborts loudly.
- Never overwrite or delete human-authored content in the Notion page; only fill
  empty/placeholder fields and add missing items.
- Only the entry for the target week is edited; other weeks and the Alert Tracker are
  never touched.
- The only Slack channel post is the `#pod-discovery-infra-internal` status update; the
  report is never posted to a channel.
- The DM goes to exactly one person: the `primary` resolved in Step 1 (the outgoing
  primary). Never the secondary, shadow or incoming on-call; never a guess. If the
  primary is unresolved, no DM is sent in any variant.
- Classify and bucket in ET. After-hours is 5pm–9am ET on weekdays plus all day
  Saturday and Sunday.
- Never invent root causes or resolutions.

## Success Criteria

- [ ] Slack, Notion, PagerDuty, Datadog checked in Step 0
- [ ] Target week's toggle found or created, header = Monday date + primary on-call
- [ ] All empty fields filled; no existing human content changed
- [ ] Every in-scope incident listed with pillar Yes/No, severity, root cause, resolution
- [ ] After-hours pages grouped by alert with time window and count
- [ ] Daytime pages listed in their own summary
- [ ] Recurring incidents have evidence and a prevention plan
- [ ] Primary on-call DM'd a review link (or skip reported)
- [ ] Status update posted to `#pod-discovery-infra-internal`

## References

- [Entry structure, DM and status templates](references/report.md)
