# Summarize Alerts

Summarize Ads backend alerts over the requested time window into three follow-up categories for the on-call engineer: **Investigate**, **Confirm fix landed**, and **Noisy / can ignore**.

## Rules

- **Read-only.** Never ack, resolve, reassign, or merge PagerDuty incidents; never edit Datadog monitors, flip settings, trigger rollbacks, or post to Slack channels unless the user explicitly asks in an interactive session.
- **Evidence-only.** Never invent root causes, merge states, or deploy outcomes. Mark unverified state as `Unconfirmed` or `Unknown`.
- **Reactive tool checks.** Call tools directly (see [tools-reference.md](../references/tools-reference.md)). Only if a tool call fails with an auth, connection, or missing-server error, follow [oncall-setup.md](../references/oncall-setup.md).
- **Never count `Recovered:` cards as alerts.** Pair `Recovered:` cards in `#ads-oncall-alerts` with their matching trigger cards only to determine recovery state and duration.

## Steps

### 1. Resolve the time window

Parse `since` and `until` from the caller's message (for example `"last 24 hours"`, `"overnight"`, `"today"`, `"since Monday 10:00 AM ET"`, `"Nov 16 to Nov 20"`, or `"past 7 days"`):

- Default `until` to `now` when the message gives only a start time or relative duration.
- Default to the **last 24 hours** (`[now - 24h, now]`) when the message requests a summary without naming a timeframe, and note `"default last 24 hours"` in the summary header.
- Interpret wall-clock times and day boundaries in the caller's timezone if known, otherwise `America/New_York` (ET, the Ads rotation timezone).
- Convert `since` and `until` to ISO 8601 UTC for PagerDuty and GitHub, Unix seconds for Slack `oldest` / `latest`, and Unix milliseconds for Datadog links.

### 2. Collect and deduplicate alerts

1. **PagerDuty (`Pagerduty-mcp`)**:
   - Call `browse_incidents` (`action: "list"`, `service_ids: ["PORMKDU", "PGSLJ51"]`, `statuses: ["triggered", "acknowledged", "resolved"]`, `since`, `until`, `limit: 20`), paginating with `offset` (`20, 40, ...`) while `truncated` is `true`.
   - When `until` is `now`, also call `browse_incidents` (`action: "list"`, `service_ids: ["PORMKDU", "PGSLJ51"]`, `statuses: ["triggered", "acknowledged"]`, `limit: 20`, paginating if `truncated` is `true`) with no `since` filter to catch carry-over open incidents created before `since`. Deduplicate by `incident_id` and tag carry-over incidents as `opened <time> (before window)` without adding them to the in-window trigger count.
   - Call `browse_incidents` (`action: "list_alerts"` and `action: "list_notes"`, `limit: 20`, paginating via `offset` if `truncated` is `true`) on returned incidents to collect `monitor_id`, scope `group` / `tags`, `event_id`, `client_url`, and responder notes.
2. **Slack (`Slack` MCP)**:
   - Read `#ads-oncall-alerts` (`C0C0XCX1G30`, `response_format: "detailed"`), `#ads-oncall-alerts-pd` (`C0CBTCD7YBT`), and `#be-ads-oncall` (`C0C65K84TEY`) with `oldest = since` and `latest = min(until + 30m, now)` (using the 30-minute tail past `until` only to pair `Recovered:` cards and replies for triggers inside `[since, until]`), paginating with `cursor` while `next_cursor` is returned.
   - Call `slack_read_thread` on in-window alert cards with `reply_count > 0` and on incident/alert threads in `#be-ads-oncall`. Distinguish **human** responder replies from `PagerDuty` lifecycle bot replies (`Status changed to Resolved`) and automated `Cursor` triage bot replies (`*[<Category>] ...*`).
3. **Pair recoveries, deduplicate, and cluster**:
   - Count only trigger cards (`Triggered:`, `Re-Triggered:`, `Warn:`, `Alert:`, `No data:`) whose timestamp falls in `[since, until]`. Attach matching `Recovered:` cards (`monitor_id` + `group`) to compute alert duration.
   - Deduplicate `#ads-oncall-alerts` trigger cards against PagerDuty alerts when they share `event_id`, or share `(monitor_id, group)` within 5 minutes of `created_at`: merge Slack thread context and recovery time into the PagerDuty incident instead of counting twice. Keep unmatched `#ads-oncall-alerts` trigger cards as **Slack-only alerts**.
   - Group occurrences into **alert clusters** by `monitor_id` (or `body.cef_details.event_class`). Merge distinct `monitor_id`s into one cluster only when PD/Slack context ties them to the same root cause, deploy, or fix PR.

### 3. Check live monitor state and verify candidate fixes

1. **Live monitor state**: Fetch current state (`Alert`, `Warn`, `No Data`, or `OK`) for all distinct `monitor_id`s in scope via `search_datadog_monitors` or a batched `MonitorsApi.getMonitor` call in `execute_code`.
2. **Detect tracked fixes**: Check PD `list_notes`, Slack threads (`#ads-oncall-alerts-pd`, `#ads-oncall-alerts`, `#be-ads-oncall`), and `cursor-github` `search_pull_requests` (`Faire/backend` and `Faire/platform-configs` updated since `since`) for a concrete fix tied to the cluster:
   - A GitHub PR (`https://github.com/Faire/backend/pull/<n>` or `https://github.com/Faire/platform-configs/pull/<n>`) or fix commit, **or**
   - A human-reported service rollback, Faire Admin setting flip, XP dial-down, or scaling change.
   - **Exclude non-fixes**: do **not** treat `blob/main/...` source links, bare `"looking into this"` comments, unacted `*Recommended actions*` lines from `Cursor` triage bot replies, or PRs closed without merging (`state: "closed"`, `merged: false`) that have no replacement as tracked fixes.
3. **Verify whether each tracked fix landed** (read-only):
   - **`Faire/backend` PR**: call `get_pull_request`.
     - Open (`merged: false`): mark **`Needs merge`**.
     - Merged (`merged: true`): query `get_change_stories` (`story_types: ["deployment"]`, `env: "production"`) on the affected service from `merged_at` to `now`. When a deploy commit SHA is present, call `compare_commits` (`owner: "Faire"`, `repo: "backend"`, `base: merge_commit_sha`, `head: deployed_sha`) to confirm `status` is `"ahead"` or `"identical"` before marking **`Landed — confirm stability`**. Otherwise mark **`Needs deploy`** and link Release Tool (`https://release-tool.faire.team/`).
   - **`Faire/platform-configs` PR**: call `get_pull_request`.
     - Open (`merged: false`): mark **`Needs merge`**.
     - Merged (`merged: true`): for monitor `.tf` edits, check `MonitorsApi.getMonitor` (`modified` timestamp and live query/thresholds) against `merged_at`; for service scaling/Kubernetes edits, check `get_change_stories` (`story_types: ["kubernetes", "scale"]`) after `merged_at`. Mark **`Landed — confirm stability`** when live in Datadog, otherwise **`Needs Spacelift apply`**.
   - **Rollback or setting/XP flip** (no PR): check `get_change_stories` (`story_types: ["deployment", "feature_flag", "configuration"]`) or `EventsApi.searchEvents` (`env:production source:change_tracking change_kind:(deployment OR feature_flag OR configuration)`) around the reported timestamp. Mark **`Landed — confirm stability`** when visible (noting if a permanent code/config PR is still needed), otherwise **`Unconfirmed in Datadog — verify change`**.
   - **Post-fix recurrence**: When a fix has a confirmed prod rollout/apply timestamp (`landed_ts`), check whether any alert in the cluster triggered at `trigger_ts > landed_ts` and whether the monitor still evaluates `Alert`, `Warn`, or `No Data` past one full evaluation window after `landed_ts`.

### 4. Classify each cluster into one follow-up bucket

Evaluate rules **1 -> 2 -> 3** in order and stop at the first match so every cluster appears in **exactly one** bucket:

1. **Investigate** — Assign here when **any** of the following holds:
   - **Fix did not hold**: A tracked fix has a confirmed rollout (`landed_ts`), **and** either the monitor re-triggered after `landed_ts` or still evaluates `Alert`, `Warn`, or `No Data` past one evaluation window after `landed_ts`.
   - **Open with no tracked fix**: No tracked fix exists, **and** either at least one PD incident is `triggered` or `acknowledged` (if the Datadog monitor is now `OK`, note `"Monitor now OK; verify impact and resolve PD #<number>"`) **or** the Datadog monitor currently evaluates `Alert`, `Warn`, or `No Data` for that scope group.
   - **Unreviewed high-risk or recurring resolved alert**: No tracked fix exists, the cluster is resolved and currently `OK`, and at least one occurrence lacks a human `"benign / no action"` note and meets any of:
     - Triggered a **non-self-healing monitor** (`ads-slotting-events` or `ads-auction-result-events` publish failures or >1MB payload warnings, or `ads-server` Redis CPU saturation),
     - High severity (`urgency: "high"` in PD, or `Alert:` / `No data:` for Slack-only) not already verified as `[Noisy / self-resolved]` with `*Confidence*: High` by thread triage,
     - Existing `Cursor` thread triage classified it as `Deploy regression`, `Latency / timeout`, `Error rate spike`, `Downstream dependency`, `Infra / capacity`, or `Unknown`, **or**
     - Low severity (`urgency: "low"` or `Warn:`) firing **2 or more unreviewed times** on `(monitor_id, group)` without `[Noisy / self-resolved]` thread triage — run a quick Datadog spot-check ([triage-rules.md § Real impact check](../references/triage-rules.md#real-impact-check)) and keep in **Investigate** unless slotting, spend, and service errors stayed normal. For deep root-cause debugging on an item, point to [triage-alert.md](triage-alert.md).
2. **Confirm fix landed** — Assign every remaining cluster that has a **tracked fix** (`Needs merge`, `Needs deploy`, `Needs Spacelift apply`, `Unconfirmed in Datadog — verify change`, or `Landed — confirm stability`). If a PD incident is still `triggered` or `acknowledged` or the monitor is still alerting while awaiting merge/deploy (or within its first evaluation window post-deploy), prefix the bullet state with `OPEN —`.
3. **Noisy / can ignore** — Assign all remaining clusters (resolved, monitor currently `OK`, no open PD incident, no tracked fix, and zero unreviewed impact — covering single low-severity blips on self-healing monitors, multi-occurrence transient warnings verified `[Noisy / self-resolved]` with zero delivery/spend/error impact, and alerts a human responder marked benign). Collapse all occurrences per `monitor_id` onto one bullet with count and max duration. When a noisy monitor fired **3 or more times** in the window, append a short link to its `Faire/platform-configs` monitor `.tf` path as an optional tuning candidate.

### 5. Output

Write the summary for an on-call engineer who reads it in Slack. Follow [SKILL.md § Writing style](../SKILL.md#writing-style) (ASD-STE100).

Format rules:

- Do not use tables. Slack does not show Markdown tables.
- Do not use code blocks (three backticks).
- Do not use the tilde character. Slack shows text between two tildes as strikethrough. Write "approximately".
- Use inline code only for identifiers: monitor IDs, service, metric, setting, and file names. Do not put numbers, times, or percentages in inline code.
- Give times in the user's time zone, or ET if the zone is not known. Write the zone label one time for each time. Do not add the UTC time.
- Write Slack links as `<url|label>`. Do not show raw URLs.
- Keep all three section headers even when a section is empty; write `• None.` under any empty section.
- If the window contains more than 5 noisy monitors, list the top 5 by alert count and roll the rest into one final bullet (`• *Other single low-urgency blips*: <M> alerts across <K> monitors, all auto-resolved and now OK.`).
- Keep the reply below 2,500 characters.

When the window has zero alerts and zero carry-over open incidents, send this two-line all-clear (do not send the text fence):

```text
*Ads Backend Alert Summary — <start_time> to <end_time>*
0 alerts in this window and 0 open incidents. All monitors in scope are OK.
```

Otherwise use this structure (do not send the text fence):

```text
*Ads Backend Alert Summary — <start_time> to <end_time>*
<total_triggers> alerts in window (<pd_count> PagerDuty, <slack_only_count> Slack-only) across <cluster_count> monitors · <open_count> open

*Investigate (<investigate_count>)*
• *<Alert or monitor title>* (<count> alerts, <current state, for example "PD #12345 triggered" or "resolved after 6 minutes, now OK">): <One sentence on why follow-up is needed.> <One imperative next action.> <<monitor_url>|Monitor <monitor_id>> · <<pd_or_slack_url>|<PD #<number> or Slack thread>>

*Confirm fix landed (<confirm_count>)*
• *<Alert or monitor title>* (<Needs merge | Needs deploy | Needs Spacelift apply | Unconfirmed in Datadog — verify change | Landed — confirm stability>): <One sentence giving PR or change state, deploy or apply status, and alert count since the change.> <One imperative check.> <<fix_url>|<PR #<number> or Release Tool or Admin setting>> · <<monitor_url>|Monitor <monitor_id>>

*Noisy / can ignore (<noisy_monitor_count> monitors, <noisy_alert_count> alerts)*
• *<Monitor title>* (<count> alerts, max <duration>, now OK): <One sentence stating why no action is needed.> <<monitor_url>|Monitor <monitor_id>>
```

Example bullets:

```text
• *[Kafka][Error] ads-auction-result-events publish errors* (1 alert, PD #88412 resolved after 4 minutes, now OK): High-urgency page auto-resolved with no responder note, and lost pricing events do not self-heal. Check `ads-server-web` error logs around 3:12 AM ET. <https://faire.datadoghq.com/monitors/291044112|Monitor 291044112> · <https://faire.pagerduty.com/incidents/Q1ABC2DEF3GHIJ|PD #88412>
• *[Ranking][Latency] High p99 ranking latency on us-east-1 catnav* (Needs deploy): PR #324507 merged at 10:15 AM ET, and no production `search-web` deploy includes that commit yet. Confirm the production deploy in Release Tool. <https://github.com/Faire/backend/pull/324507|PR #324507> · <https://release-tool.faire.team/|Release Tool> · <https://faire.datadoghq.com/monitors/180318785|Monitor 180318785>
• *[Slotting][Outcome] Large sudden drop in ads slotted ratio for mobile_app catnav* (4 alerts, max 4 minutes, now OK): Transient `insufficient_ads_candidates` dips self-recovered to 100% with 0 service errors and normal spend. Consider tuning `min_failure_duration` in `slotting_outcome_change_large_sudden_drop_in_ads_slotted_ratio.tf`. <https://faire.datadoghq.com/monitors/344066691|Monitor 344066691> · <https://github.com/Faire/platform-configs/blob/main/infra/terraform/ads/datadog-monitors/ads-delivery/slotting_outcome_change_large_sudden_drop_in_ads_slotted_ratio.tf|Monitor Terraform>
```
