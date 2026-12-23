# Templates

Three artifacts:

1. **Notion week entry** — the toggle written into Weekly Notes on the DI&E On-Call
   Notes page.
2. **Slack DM** — sent to the primary on-call with a review link.
3. **Slack status update** — posted to `#pod-discovery-infra-internal` every run.

---

## Notion week entry

Page: <https://app.notion.com/p/faire/DI-E-On-Call-Notes-c2c0c80a27bb42dcb6173e5d061740c8>
(ID `c2c0c80a27bb42dcb6173e5d061740c8`), section **Weekly Notes**. One toggle per
week, newest first, matching the "Add week" template button.

Toggle header: `Week of [<date Monday>] - [<primary on-call user mention>]`

Body, in this order:

```text
*Get numbers from the Weekly Deep Dive section in [Discovery BE Oncall KPI Dashboard](https://app.mode.com/indigofair/reports/adb68a2d5b1d)*   (always include this italic line with the dashboard link)
- SEV0/1 Incidents #: <n>
- SEV2 Incidents #: <n>
- After-hours actionable pages # (5pm - 9am ET, incl. weekend): <n>
- After-hours non-actionable pages # (5pm - 9am ET, incl. weekend): <n>
- Daytime pages # (9am - 5pm ET, weekdays): <n>
- Incidents Summary
  - [#incident-YYYYMMDD-name](slackChannel://...)
    - Discovery pillar incident: Yes (<area>) | No (<owning team/area>)
    - Severity: SEVn
    - Root cause: ...
    - Resolution: ...
- Actionable After-hours Pages Summary
  - [**<alert name>**](slackMessage://...) (<day time window>, <count>x)
    - Root cause: why it paged
    - Resolution: the on-call's fix, or who or what resolved it
    - Worth alerting on: Yes/No, with the reason (and the tuning/reroute fix if No)
- Non-Actionable After-hours Pages Summary
  - [**<alert name>**](slackMessage://...) (<day time window>, <count>x)
    - Root cause: why it paged
    - Resolution: no action by the on-call; say who or what resolved it (plus any follow-up)
    - Worth alerting on: Yes/No, with the reason (and the tuning/reroute fix if No)
- Daytime Pages Summary
  - [**<alert name>**](slackMessage://...) (<day time window>, <count>x)
    - Root cause: why it paged
    - Resolution: the on-call's fix, or who or what resolved it
    - Worth alerting on: Yes/No, with the reason (and the tuning/reroute fix if No)
- Improvements made to reduce non-actionable After-hours pages (if any)
  - <alert name>
    - <resolution>
```

Entries under "Improvements made" may also cover pages outside after-hours, written as
`(non after-hour but) <alert link>` with the temporary threshold change or mute and a
note that it must be restored.

Link formats (use exactly these; Notion drops any other shape):

- Incident channel: `slackChannel://faire.enterprise.slack.com/<CHANNEL_ID>`, for
  example `slackChannel://faire.enterprise.slack.com/C0CC9H8PQ8J`.
- Alert thread: `slackMessage://faire-wholesale.slack.com/<CHANNEL_ID>/<ts>/<ts>`, where
  `<ts>` is the alert message's timestamp with the dot (permalink `p1792723871155439`
  becomes `1792723871.155439`) written twice, for example
  `slackMessage://faire-wholesale.slack.com/C0BLXK4AJUE/1792723871.155439/1792723871.155439`.
- When no alert thread exists, the PagerDuty incident URL
  (`https://faire.pagerduty.com/incidents/<ID>`) is an accepted link.

The template above is indented with spaces for readability. When writing to Notion with
`notion-update-page`, indent each nesting level with one **tab** (Notion-flavored
Markdown requires tabs).

Writing rules:

- Page counts are absolute totals of individual pages (one alert that paged 12 times
  counts as 12), never unique alerts. Alert entries are grouped by name with a time
  window and count only to keep the list short.
- After-hours is 5pm–9am ET on weekdays plus all day Saturday and Sunday.
- Counts use SEV0/1 and SEV2 incidents that are Discovery pillar incidents or where the primary or secondary was involved, even if someone else handled them.
- Root cause: concrete and causal (what failed and why; at most one number for the
  scale). Resolution: what fixed it plus follow-ups with ticket links.
- Be brief: each field is one sentence, two at most (about 40 words). Lead with the cause, link instead of explaining, and skip timelines, per-minute numbers and who-said-what. When unsure, cut.
- An after-hours page covered by an incident should name the incident channel in its
  resolution.
- No incidents or pages in a section: write `None this week`.
- Default template values (`SEV0/1 Incidents #: 1`, `SEV2 Incidents #: 0`,
  `#incident-channel`, `Alert name`, `[Yes/No]`) are placeholders to replace, not data,
  but only when the rest of the toggle is still untouched template text. Anything else
  already in the toggle is human-authored and is preserved.

---

## Slack DM (primary on-call)

Plain Slack mrkdwn; do not wrap in code blocks. Brief.

```text
:notebook: *DI&E on-call notes for {rotation_start_date} are ready for your review.*

<{notion_entry_url}|Open the DI&E On-Call Notes page>, then look for the *Week of {rotation_start_date}* toggle at the top of Weekly Notes.

• _SEV-0/1 Incidents #:_ *{sev_0_1_count}*  ·  _SEV-2 #:_ *{sev_2_count}*
• _After-hours pages (5pm–9am ET, incl. weekend):_ *{actionable_count}* actionable / *{non_actionable_count}* non-actionable

{review_notes}

This was drafted automatically from PagerDuty, Datadog and Slack. Please review and edit anything that's off before the weekly meeting.

_<https://github.com/Faire/backend/blob/main/.agents/skills/discovery-infra-on-call-backend-notes-generator/SKILL.md|Skill>_
```

| Placeholder             | How to fill                                                                                                                                                                         |
| ----------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `{rotation_start_date}` | Monday date, `Mon DD, YYYY`                                                                                                                                                         |
| `{notion_entry_url}`    | URL of the DI&E On-Call Notes page. The Notion tools do not expose toggle block IDs, so do not invent an anchor. Not used by the "nothing written" variant below, which has no link |
| `{review_notes}`        | Bulleted low-confidence calls to double check: ambiguous Discovery-pillar Yes/No, "lightweight ack" incidents, human-entered counts that differ from computed. Omit if none         |

### Degraded DM variants

Used instead of the template above when the Notion write did not fully succeed. Same
plain Slack mrkdwn; `{rendered_entry}` is the entry text rendered from the structure
above, with tab indentation.

**Nothing written** (Notion unavailable, the Weekly Notes section was restructured, or
the first edit returned `no_match`). No link; the primary pastes the entry manually:

```text
:warning: *DI&E on-call notes for {rotation_start_date} were not written to Notion.*

{failure_reason}. Please paste the entry below into the Weekly Notes section of the DI&E On-Call Notes page and edit anything that's off before the weekly meeting.

{rendered_entry}

_<https://github.com/Faire/backend/blob/main/.agents/skills/discovery-infra-on-call-backend-notes-generator/SKILL.md|Skill>_
```

**Partially written** (an earlier edit applied, then a later one returned `no_match` or
the page diff failed). Link the toggle and do not ask for a whole-entry paste:

```text
:warning: *DI&E on-call notes for {rotation_start_date} were only partly written to Notion.*

<{notion_entry_url}|Open the DI&E On-Call Notes page> and look for the *Week of {rotation_start_date}* toggle at the top of Weekly Notes. {failure_reason}. The toggle may be incomplete: please review it and only add what is missing. Do not paste the whole entry over it. The full draft is below for reference.

{rendered_entry}

_<https://github.com/Faire/backend/blob/main/.agents/skills/discovery-infra-on-call-backend-notes-generator/SKILL.md|Skill>_
```

| Placeholder        | How to fill                                                                                                                                                  |
| ------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `{failure_reason}` | One short sentence: what stopped the write (for example `Notion was unavailable` or `an edit returned no_match`)                                             |
| `{rendered_entry}` | The full entry text in the structure above, in a Slack code block, nested with tabs (as in the Step 4 write) so it keeps its nesting when pasted into Notion |

---

## Slack status update

Posted as a **channel message** to `#pod-discovery-infra-internal` (`C08HWHQ7YG7`).

```text
{run_status} *DI&E on-call notes — {rotation_start_date}*
_On-call:_ *{on_call_names}*

• _SEV-0/1 Incidents #:_ *{sev_0_1_count}*  ·  _SEV-2 #:_ *{sev_2_count}*
• _After-hours pages (5pm–9am ET, incl. weekend):_ *{actionable_count}* actionable / *{non_actionable_count}* non-actionable
• _Notion:_ {notion_link_or_note}
• _DM:_ {dm_result}

{status_notes}

_Automated status from the <https://github.com/Faire/backend/blob/main/.agents/skills/discovery-infra-on-call-backend-notes-generator/SKILL.md|on-call notes skill>._
```

| Placeholder             | How to fill                                                                                                                                                                                                                                                  |
| ----------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `{run_status}`          | `:white_check_mark: SUCCESS`, `:warning: PARTIAL`, or `:rotating_light: FAILED`                                                                                                                                                                              |
| `{on_call_names}`       | Primary and secondary, plus the shadow when one is on the schedule; `(unavailable)` if unresolved                                                                                                                                                            |
| counts                  | As computed; `—` if the run failed before they were computed                                                                                                                                                                                                 |
| `{notion_link_or_note}` | `<{notion_entry_url}\|Open the page>` on success; `<{notion_entry_url}\|Open the page>` plus `(may be incomplete)` for a partial write; `(Notion unavailable — entry not written)` when nothing was written. Say `created` or `filled existing` for the week |
| `{dm_result}`           | `sent to <user>`, `skipped — primary unresolved`, or `not sent — <reason>`                                                                                                                                                                                   |
| `{status_notes}`        | One short line per degradation or preserved human edit (e.g. `:warning: PagerDuty unavailable — on-call from Slack handoff`). Omit on a clean SUCCESS                                                                                                        |
