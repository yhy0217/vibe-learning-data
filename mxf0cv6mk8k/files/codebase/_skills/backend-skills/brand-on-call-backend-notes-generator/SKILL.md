---
name: brand-on-call-backend-notes-generator
description: >
  Generate a Brand on-call rotation handoff: creates a Brand-specific Notion handoff
  page, then sends a Slack DM notification. Use send-to=primary to DM the outgoing
  primary Brand on-call. Use at the end of a Brand on-call rotation, or when an
  automation invokes this skill for the weekly Brand handoff.
metadata:
  id: 8f3a2c1d-4e5b-6a7c-9d0e-1f2b3c4d5e6f
  version: 1
  product_area: BRAND
---

# Brand On-Call Backend Notes Generator

Generate a Brand on-call rotation handoff by:

1. Writing the full handoff to the Brand Notion handoff database using the Brand
   "Week of" template.
2. Sending a brief Slack DM notification that links to the Notion page.

The primary invocation path is a **scheduled Cursor automation** that runs this
skill at the end of each Brand rotation. The automation run output always includes
the Notion page URL and the rendered Slack DM text. The skill never posts directly
to a Slack channel.

Templates and placeholder specs live in [references/report.md](references/report.md).

## When to Use This Skill

- A scheduled Cursor automation invokes this skill at the end of a Brand rotation
- A human manually asks to generate, draft, or summarize the Brand on-call rotation
  handoff (uncommon; automation is the expected path)

Do not use this skill when:

- The request is for a non-Brand rotation
- The user wants the skill to publish directly to `#pillar-brand-oncall`; this
  skill only creates the Notion draft and sends a DM
- The user wants to summarize or copy an already-posted handoff; this skill should
  generate the handoff before it is posted
- The request is for a live incident postmortem; use the appropriate RCA skill
  instead

## Inputs

`send-to` is the only caller-supplied input and is **required**. Everything else is
inferred from today's date and the data sources below. If `send-to` is not
provided, ask before proceeding.

### `send-to` (required)

Determines who receives the Slack DM notification. Case-insensitive.

| Value                               | Behavior                                                                                                                                                                                                                                                                                                                                |
| ----------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `primary`                           | DM the **outgoing** primary Brand on-call for the completed rotation (who was primary during the past week, not the incoming primary). Resolve from PagerDuty schedule `PY446QI` at `rotation_end` (Sunday 23:59 ET), not at automation run time. If ambiguous, return in the automation run output only with a note; do not send a DM. |
| `@<slack-username>` or `<username>` | Resolve and DM that Slack user. Strip any leading `@` before lookup. If lookup fails, return in the automation run output only with a one-line note; do not send a DM.                                                                                                                                                                  |

A bare username without a leading `@` is treated identically to `@<username>`.

For the scheduled Brand automation, always pass `send-to=primary`.

The automation run output always includes a confirmation line identifying the DM
recipient (e.g., `_DM'd to @<user> (UXXXXX)._`).

> **Important**: The Slack DM is an _unedited draft_. The recipient should:
>
> 1. Open and review the Notion page (edit as needed)
> 2. Copy+paste the final handoff into `#pillar-brand-oncall`
>
> Before posting, confirm:
>
> - All rotation pages are included and correctly classified
> - Root causes, resolutions, and follow-ups are accurate
> - Any `(unavailable - please fill in)` fields are filled in
> - Nothing from the rotation was missed

## Resolved Values

| Value                | How to obtain                                                                                                                            |
| -------------------- | ---------------------------------------------------------------------------------------------------------------------------------------- |
| `rotation_start`     | Monday 00:00 America/New_York at the start of the most recently **completed** Mon–Sun week (see Step 1).                                 |
| `rotation_end`       | Sunday 23:59 America/New_York at the end of that same completed week (`rotation_start` + 6 days).                                        |
| `rotation_start_iso` | `rotation_start` as `YYYY-MM-DD` for Notion `<mention-date>` in the page title.                                                          |
| `on_call_developers` | Primary engineer on Brand PagerDuty schedule `PY446QI` and secondary engineer on Brand PagerDuty schedule `PNX1VZ8` during the rotation. |
| `outgoing_primary`   | Brand primary on-call for the completed rotation (`PY446QI` at `rotation_end`).                                                          |
| `incoming_primary`   | Brand primary on-call for the next rotation (`PY446QI` at the Monday 00:00 ET after `rotation_end`).                                     |

If today is mid-rotation, default to the most recently completed Mon-Sun window.
If the automation prompt or user explicitly asks for a different window, accept
their dates but echo the resolved window back in the run output.

All rotation boundaries and after-hours page boundaries are in America/New_York.
After-hours pages are alerts that fired between 18:00 and 09:00 ET.

## Data Sources

Pull from all available sources before drafting.

1. Brand Notion handoff database

   - Data source: `collection://9d6f434b-b704-44bc-9594-d8da7e5da358`
   - Data source name: `Brand on-call Handoff Comms`
   - Template: `Week of`
   - Template ID: `3aa2efb5c25a802bba4ee787a956da49`

2. Slack channels

   - `#incidents` - company-wide incident declarations; use as the authoritative
     incident inventory for the rotation window.
   - `#pillar-brand-oncall-alerts` (`C04HV66KT5H`) - PagerDuty alert feed for
     Brand on-call; use to classify pages by reading bot messages and threads.
   - `#pillar-brand-oncall` (`C04B9L6K3H7`) - Brand handoff and discussion channel;
     use for non-handoff root-cause context from the rotation window only (never
     already-posted handoff messages).

3. PagerDuty schedule

   - Brand primary on-call schedule: <https://faire.pagerduty.com/schedules/PY446QI>
   - Brand secondary on-call schedule: <https://faire.pagerduty.com/schedules/PNX1VZ8>
   - Use both schedules to identify the primary and secondary on-call engineers for
     the rotation.

If Slack, PagerDuty, or Notion is unavailable, note it in the rendered report and
DM. Never fabricate data.

## Workflow

### Step 1: Resolve the rotation window and on-call

Compute the most recently completed Mon–Sun rotation in ET:

1. Let `current_week_monday` be the Monday 00:00 ET on or before today (the start of
   the in-progress Mon–Sun week).
2. Set `rotation_start` to `current_week_monday` minus 7 days.
3. Set `rotation_end` to the Sunday 23:59 ET at the end of that week (`rotation_start`
   - 6 days).

This always selects the week that ended on the most recent Sunday before the
in-progress week — never the current, incomplete Mon–Sun window. Convert boundaries
to UTC for downstream queries.

Pull the primary Brand on-call engineer from PagerDuty schedule `PY446QI` and the
secondary Brand on-call engineer from PagerDuty schedule `PNX1VZ8`, plus anyone
who covered a handoff mid-week. Capture Slack member IDs or emails so incident
involvement can be identified.

Also record the **outgoing** primary for the completed rotation and the **incoming**
primary for the next rotation:

- **Outgoing**: engineer who was Brand primary during the completed rotation.
  Resolve from PagerDuty schedule `PY446QI` at `rotation_end` (Sunday 23:59 ET).
- **Incoming**: engineer who is Brand primary for the next rotation. Resolve from
  PagerDuty schedule `PY446QI` at the Monday 00:00 ET immediately after
  `rotation_end`.

When `send-to = primary`, the DM recipient is the outgoing primary. Do not use
whoever is primary when the automation runs if the schedule has already handed off.
If primary cannot be resolved unambiguously, set a `dm_recipient_unresolved` flag so
Step 6 skips the DM rather than messaging the wrong person.

If `send-to` is an `@<slack-username>` value, no PagerDuty-side DM recipient
resolution is needed in this step.

If PagerDuty is unavailable, read the `#pillar-brand-oncall` channel topic as a
fallback for on-call names. The topic names the **incoming** primary for the week
after the completed rotation; infer the outgoing primary from the prior week's topic
or from Slack/PagerDuty alert acknowledgements when needed. Mark PagerDuty as
unavailable in the report. If the outgoing primary still cannot be resolved for the
DM, set `dm_recipient_unresolved`.

### Step 2: Classify Brand pages from Slack

Read all PagerDuty bot messages in `#pillar-brand-oncall-alerts` within the
rotation window.

For each page notification:

- Count every PagerDuty incident in the top-line `Total Number of PD incidents`.
- Include **every** incident (including low-urgency) in the actionable or
  non-actionable page summaries.
- Capture the incident title from the PagerDuty bot message (the link label text,
  e.g. `Error rate for job handling is high on safetykit-webhook-event (Brand
oncall)`). Use this title as the link text in the handoff, not the incident ID.
- Convert the fire time to ET and flag after-hours pages outside `[09:00, 18:00)`.
- Read the thread to determine time to resolve, human acknowledgements, and whether
  the page auto-resolved.
- Classify each page as actionable or non-actionable.

Actionable pages are pages where a human investigated, acknowledged, discussed,
escalated, or where the root cause required follow-up. Non-actionable pages are
short-lived auto-resolved alerts with no human action needed.

### Step 3: Identify relevant incidents

Read `#incidents` within the rotation window and collect every linked
`#incident-YYYYMMDD-*` channel.

Classify an incident as Brand-relevant if any of the following is true:

- Brand on-call was paged for it.
- The primary or secondary Brand on-call participated in the incident channel.
- The incident affected a Brand-owned surface.
- Brand was leading mitigation, investigation, rollback, or follow-up.
- Non-handoff discussion in `#pillar-brand-oncall` during the rotation window
  mentions the incident (do not use already-posted handoff messages as evidence).

For each relevant incident, capture the incident link, severity, involvement,
root cause, resolution, and follow-up.

### Step 4: Draft the handoff content

Render the report using [references/report.md](references/report.md).

The Notion content must include only handoff material meant to be copy+pasted into
`#pillar-brand-oncall`:

- Summary counts
- What went well
- Incidents Summary
- Actionable Pages Summary
- Non-Actionable Pages Summary

Include every Brand-relevant incident from Step 3 in **Incidents Summary**. For
incidents that also appear as PagerDuty pages, cross-reference the matching page
summary rather than duplicating root-cause detail.

Do **not** include Review Notes or posting instructions in Notion; those belong in
the Slack DM only.

Use `Unknown` or `(unavailable - please fill in)` for missing fields. Do not
invent root causes, resolutions, or follow-up actions.

Also draft `{review_notes_content}` for the Slack DM (data source availability,
ambiguous classifications, unresolved Notion person properties, and anything needing
human review). Omit the Review notes section from the Slack DM when there is
nothing to report.

### Step 5: Create the Brand Notion handoff

Using the Notion MCP:

1. Resolve Notion person IDs for `outgoing_primary` and `incoming_primary` using
   `notion-get-users`. Prefer the email on the PagerDuty schedule user object. If
   unavailable, fall back to `profile.email` from the Slack user profile. If neither
   yields an email, attempt a name match against Notion users and flag the match as
   unconfirmed in `{review_notes_content}`.
2. Call `notion-create-pages` with:
   - `parent.data_source_id`: `9d6f434b-b704-44bc-9594-d8da7e5da358`
   - `pages[0].template_id`: `3aa2efb5c25a802bba4ee787a956da49`
   - `pages[0].properties.Name`: `Week of <mention-date start="{rotation_start_iso}"/>`
     (use a Notion date mention, not plain text like `Jul 20, 2026`)
   - `pages[0].properties.Outgoing`: `["user://{outgoing_primary_notion_user_id}"]`
   - `pages[0].properties.Incoming`: `["user://{incoming_primary_notion_user_id}"]`
3. Capture the returned page URL as `{notion_page_url}`.
4. Replace or fill the template sections with the generated content from
   [references/report.md](references/report.md).
5. If either Notion person ID cannot be resolved confidently, create the page
   without that property and include a note in `{review_notes_content}` for the
   Slack DM.

If the template application is asynchronous, poll `notion-fetch` on the new page up
to 5 times at 3-second intervals until the page body contains at least one non-empty
block. If the page is still empty after 5 attempts, proceed with the content update
and note in `{review_notes_content}` that the template may not have applied
correctly. If Notion is unavailable, return the full report text in the automation
run output and skip the DM unless `send-to` can still be resolved and the DM clearly
says Notion creation failed.

### Step 6: Send the Slack DM notification

Render the Slack DM from [references/report.md](references/report.md) as a single
flat message (no `>` blockquotes). Review notes belong in the Slack DM only, not in
Notion.

Resolve the recipient from `send-to`:

- **`primary`**:
  1. If `dm_recipient_unresolved` is set from Step 1, return a skip note in the
     automation run output and do not send a DM.
  2. Otherwise, look up the outgoing primary's Slack user, send the DM, and confirm
     in the automation run output.
- **`@<slack-username>` or `<username>`**:
  1. Resolve the username via the Slack MCP. Strip any leading `@` before lookup.
  2. If lookup fails, return `_DM skipped: Slack user @<value> could not be resolved._`
     in the automation run output and do not send a DM.
  3. Otherwise, send the DM and confirm in the automation run output.

Send exactly one Slack DM. Always return the DM text and Notion page URL in the
automation run output.

## Invariants

- `send-to` is **required**; ask before proceeding if it is missing. Unrecognized
  values prompt a clarification request rather than a silent default.
- The skill never posts directly to `#pillar-brand-oncall`.
- When `send-to = primary`, the DM goes to the outgoing primary for the completed
  rotation (past week), not the incoming primary.
- The DM goes to exactly one recipient. Never DM the secondary.
- A Brand Notion handoff page is created whenever Notion is available.
- The Slack DM and Notion URL are always returned in the automation run output.
- The Slack DM is a single flat message (no `>` blockquotes) rendered from
  [references/report.md](references/report.md).
- Review notes appear in the Slack DM only, not in the Notion page.
- The Notion page contains only handoff content to copy+paste into
  `#pillar-brand-oncall`; it does not include posting instructions or review notes.
- Missing source data is explicitly marked unavailable; it is never fabricated.
- Page times and after-hours buckets are classified in ET.
- Every PagerDuty incident in the rotation window appears in the actionable or
  non-actionable summary, including low-urgency pages.
- PagerDuty incident links use the bot message title as link text, not the
  incident ID.
- The Notion page `Name` uses `<mention-date start="YYYY-MM-DD"/>`; `Outgoing`
  and `Incoming` person properties are set on creation when resolvable.
- Brand-relevant incidents are included when Brand on-call was involved or Brand
  ownership is implicated.
- Already-posted handoff messages are not used as source material; the skill
  generates the handoff that will be reviewed and posted manually.

## Cursor Automation

This skill is designed to run from a **scheduled Cursor automation** against the
`Faire/backend` repo. Configure:

- **Trigger**: scheduled (e.g. Monday morning ET after the Mon-Sun rotation ends)
- **Repository**: `Faire/backend` (so the skill is available)
- **Tools/MCPs**: Slack, Notion, PagerDuty (if available)
- **Prompt**:

```text
Generate the Brand on-call weekly handoff using the brand-on-call-backend-notes-generator skill.

Use the most recently completed Mon-Sun rotation in America/New_York.
Use send-to=primary.
Create the Brand Notion handoff page and send the Slack DM notification.
Return the Notion page URL, Slack DM text, and any unavailable data sources.
```

Expected outcome each run:

1. A new page in `Brand on-call Handoff Comms` (Notion)
2. A Slack DM to the outgoing primary Brand on-call with the unified handoff
   notification from [references/report.md](references/report.md)
3. Automation run output with the same URLs/text for audit
4. The DM recipient reviews and edits the Notion page, then copy+pastes the final
   handoff into `#pillar-brand-oncall`

## Success Criteria

- [ ] Rotation window resolved automatically in ET.
- [ ] Brand primary on-call engineer identified from PagerDuty schedule `PY446QI`.
- [ ] Brand secondary on-call engineer identified from PagerDuty schedule `PNX1VZ8`.
- [ ] Brand pages classified from `#pillar-brand-oncall-alerts`.
- [ ] Relevant incidents discovered from `#incidents` and Brand handoff context.
- [ ] Brand Notion page created in `Brand on-call Handoff Comms` using the `Week of`
      template, with `Name` set via `<mention-date>`, and `Outgoing` / `Incoming`
      person properties filled when resolvable.
- [ ] `send-to=primary` honored; Slack DM sent to the outgoing primary Brand on-call.
- [ ] Skill never posts to `#pillar-brand-oncall`.
