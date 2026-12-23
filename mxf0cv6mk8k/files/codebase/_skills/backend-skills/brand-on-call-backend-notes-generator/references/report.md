# Report Templates

This file contains two templates:

1. Slack DM Template - the brief notification message sent to the default reviewer
   or override recipient. Rendered as Slack mrkdwn.
2. Notion Page Template - the full handoff report written to the Brand on-call
   handoff database.

## Slack DM Template

Render as plain Slack mrkdwn. Do not wrap in triple-backtick code blocks. Do not use
`>` blockquotes — the entire DM uses one flat visual style.

Always use `<{notion_page_url}|Open handoff>` for the Notion link. Never paste a
bare `{notion_page_url}`; Slack may autolink it together with the next word.

### Template

The block below documents the Slack DM body. Render it as plain Slack mrkdwn when
sending — do **not** include the ` ```text ` delimiters in the actual message.

```text
:purple_alert: *AI-generated Brand on-call handoff draft* :purple_alert:
_Week of {rotation_start_date} · Outgoing primary: {on_call_primary_name}_

*What to do*
1. Review and edit the draft in Notion: <{notion_page_url}|Open handoff>
2. Copy+paste the final handoff into <#C04B9L6K3H7|pillar-brand-oncall>

*Before you post, please confirm*
• All rotation pages are included and correctly classified
• Root causes, resolutions, and follow-ups are accurate
• Any `(unavailable - please fill in)` fields are filled in
• Nothing from the rotation was missed

*Handoff preview*
:rotating_light: *Brand On-Call Handoff — Week of {rotation_start_date}*
_On-call:_ *{on_call_developer_names}*

*Summary*
• Total PD incidents: *{total_pd_incident_count}*
• After-hours PD incidents: *{after_hours_pd_incident_count}*
• Actionable pages: *{actionable_page_count}*
• Non-actionable pages: *{non_actionable_page_count}*

*Review notes*
{review_notes_content}
```

Omit the `*Review notes*` block entirely when `{review_notes_content}` is empty.
Format each review note as a `•` bullet.

### Slack DM Placeholders

| Placeholder                       | How to fill                                                                                                                                                                       |
| --------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `{rotation_start_date}`           | Monday date, formatted as `Mon DD, YYYY`.                                                                                                                                         |
| `{on_call_primary_name}`          | Outgoing primary Brand on-call engineer name for the completed rotation.                                                                                                          |
| `{on_call_developer_names}`       | Primary and secondary Brand on-call engineer names for the rotation window.                                                                                                       |
| `{total_pd_incident_count}`       | Count of all Brand PagerDuty incidents in the rotation window, including low-urgency alerts.                                                                                      |
| `{after_hours_pd_incident_count}` | Count of Brand PagerDuty incidents that fired from 18:00-09:00 ET.                                                                                                                |
| `{actionable_page_count}`         | Count of actionable Brand page groups.                                                                                                                                            |
| `{non_actionable_page_count}`     | Count of non-actionable Brand page groups.                                                                                                                                        |
| `{notion_page_url}`               | URL of the Brand handoff page created in Notion.                                                                                                                                  |
| `{review_notes_content}`          | AI-generated notes for the reviewer: unavailable data sources, ambiguous classifications, unresolved Notion person properties, etc. Omit the whole Review notes block when empty. |

## Notion Page Template

Create the page in:

- Data source: `collection://9d6f434b-b704-44bc-9594-d8da7e5da358`
- Data source name: `Brand on-call Handoff Comms`
- Template name: `Week of`
- Template ID: `3aa2efb5c25a802bba4ee787a956da49`

Set the page `Name` property to:

```text
Week of <mention-date start="{rotation_start_iso}"/>
```

Use `{rotation_start_iso}` as `YYYY-MM-DD` (the Monday that starts the rotation).
Do not use plain text like `Week of Jul 20, 2026` in the `Name` property.

Set database person properties on page creation:

| Property   | Value                                                                 |
| ---------- | --------------------------------------------------------------------- |
| `Outgoing` | `["user://{outgoing_primary_notion_user_id}"]` for `outgoing_primary` |
| `Incoming` | `["user://{incoming_primary_notion_user_id}"]` for `incoming_primary` |

Resolve Notion user IDs with `notion-get-users`. Prefer the PagerDuty schedule user
email; fall back to Slack `profile.email`; then name match (flag unconfirmed matches
in `{review_notes_content}`). If a person cannot be resolved, omit that property and
note it in `{review_notes_content}` for the Slack DM.

### Content

```markdown
## Summary

- Total Number of PD incidents: {TOTAL_PD_INCIDENT_COUNT}
- Total Number of PD incidents after hours: {AFTER_HOURS_PD_INCIDENT_COUNT}
- Subjective rating: {SUBJECTIVE_RATING}

## What went well

{WHAT_WENT_WELL_CONTENT}

## Incidents Summary

{INCIDENTS_CONTENT}

## Actionable Pages Summary

{ACTIONABLE_PAGES_CONTENT}

## Non-Actionable Pages Summary

{NON_ACTIONABLE_PAGES_CONTENT}
```

The Notion page is the copy+paste handoff draft. Do not add Review Notes, posting
instructions, or other reviewer-only content here.

### Notion Placeholders

| Placeholder                       | How to fill                                                                                                                                                                                                     |
| --------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `{TOTAL_PD_INCIDENT_COUNT}`       | Count of all PagerDuty incidents from Brand schedule/channel during the rotation, including low-urgency alerts.                                                                                                 |
| `{AFTER_HOURS_PD_INCIDENT_COUNT}` | Count of Brand pages fired between 18:00 and 09:00 ET.                                                                                                                                                          |
| `{SUBJECTIVE_RATING}`             | `(unavailable - please fill in)` unless the outgoing on-call explicitly provided a rating during this rotation.                                                                                                 |
| `{WHAT_WENT_WELL_CONTENT}`        | `(unavailable - please fill in)` unless the outgoing on-call provided notes during this rotation outside of already-posted handoff messages. Do not copy from prior handoff posts.                              |
| `{INCIDENTS_CONTENT}`             | One bullet per Brand-relevant incident from Step 3. Include incidents even when they did not page. Cross-reference PD page summaries when both exist. Use `_None_` when no Brand-relevant incidents were found. |
| `{ACTIONABLE_PAGES_CONTENT}`      | One bullet per actionable page group. Use the PagerDuty incident title as link text (from the bot message), not the incident ID.                                                                                |
| `{NON_ACTIONABLE_PAGES_CONTENT}`  | One bullet per non-actionable page group. Use the PagerDuty incident title as link text (from the bot message), not the incident ID.                                                                            |

### Page Group Format

Use the incident title from the PagerDuty bot message in `#pillar-brand-oncall-alerts`
as the link label. In Slack, this is the text after the `|` in the incident link
(e.g. `Error rate for job handling is high on safetykit-webhook-event (Brand
oncall)`).

Single incident:

```markdown
- PD Incident: [{pagerduty_incident_title}]({pagerduty_incident_url})
  - Root cause: {root_cause}
  - Resolution: {resolution}
  - Any steps taken to prevent future pages: {prevention_or_follow_up}
```

Grouped incidents (same root cause / resolution):

```markdown
- PD Incident: [{pagerduty_incident_title_1}]({pagerduty_incident_url_1}) and [{pagerduty_incident_title_2}]({pagerduty_incident_url_2})
  - Root cause: {root_cause}
  - Resolution: {resolution}
  - Any steps taken to prevent future pages: {prevention_or_follow_up}
```

Include every PagerDuty incident from the rotation in one of the two page
summaries, including low-urgency pages. Classify low-urgency pages the same way as
other pages (actionable vs non-actionable) based on human investigation and
follow-up.

### Incident Format

```markdown
- Incident: [{incident_channel_name}]({incident_channel_link})
  - Severity: {severity}
  - Involvement: {involvement}
  - Root cause: {root_cause}
  - Resolution: {resolution}
  - Follow-up: {follow_up}
```

Use `Unknown` or `(unavailable - please fill in)` when the evidence is missing.
Never infer a root cause or follow-up that is not present in the data sources.
