# Triage Alert

Trace an Ads backend alert (or batch of open alerts) to its root cause, check real delivery and user impact, group related alerts, and output scannable read-only recovery actions.

## Rules

- **Read-only.** Never ack, resolve, reassign, or merge PagerDuty incidents; never edit Datadog monitors, flip settings, trigger rollbacks, or post to Slack channels unless the user explicitly asks in an interactive session.
- **Evidence-only.** Never guess or invent root causes. If telemetry does not establish the cause, set the category/cause to `Unknown` and list what to check next.
- **Reactive tool checks.** Call tools directly (see [tools-reference.md](../references/tools-reference.md)). Only if a tool call fails with an auth, connection, or missing-server error, follow [oncall-setup.md](../references/oncall-setup.md).

## Slack trigger rules

Apply these rules first when a message in `#ads-oncall-alerts` (`C0C0XCX1G30`) or `#ads-oncall-alerts-pd` (`C0CBTCD7YBT`) starts the run:

1. If the message title starts with `Recovered:`, stop. Do not investigate. Do not post a reply.
2. If the message is a PagerDuty card for a resolved incident, stop. Do not post a reply.
3. Triage only trigger cards: `Triggered:`, `Re-Triggered:`, `Warn:`, `Alert:`, and `No data:`.
4. Use a `Recovered:` card only as data. Get the recovery time from it to calculate the alert duration.
5. If the monitor recovered before you post, triage the trigger card one time. Give the recovery time in the reply.

## Steps

### 1. Fetch incidents and alerts

Accept a PagerDuty incident URL, a Slack alert link, or `"triage today's alerts"`.

- **1a. PagerDuty incident URL** (`https://faire.pagerduty.com/incidents/<incident_id>`): call `browse_incidents` (`action: "get"` and `action: "list_alerts"`, plus `action: "list_notes"` for existing context). Extract monitor name (`title`), PD service (`PORMKDU` or `PGSLJ51`), Datadog monitor URL and `monitor_id` (`body.cef_details.client_url`), scope tags (`body.details.tags`), monitor query (`body.details.query`), linked runbook URL (`body.details.body`), urgency/severity, and trigger timestamps. See [pagerduty-services.md](../references/pagerduty-services.md).
- **1b. Slack alert link** (`#ads-oncall-alerts-pd` `C0CBTCD7YBT` or `#ads-oncall-alerts` `C0C0XCX1G30`): read the message and thread via `slack_read_channel` / `slack_read_thread`.
  - If the card links a PagerDuty incident (`https://faire.pagerduty.com/incidents/<id>`), run **1a** on that incident ID and keep any human thread replies as context.
  - If it is a Slack-only Datadog notification in `#ads-oncall-alerts` with no PD incident (for example `Warn:` transitions or Slack-only latency headroom SLO monitors), parse `monitor_id`, `group`, `from_ts`, `to_ts`, `event_id`, query, and runbook URL from the attachment, then fetch the monitor's live state in Datadog (`search_datadog_monitors` or `MonitorsApi.getMonitor`).
- **1c. Batch (`"triage today's alerts"`)**: call `browse_incidents` (`action: "list"`) for service IDs `["PORMKDU", "PGSLJ51"]` over today's `since`/`until` window (including `triggered`, `acknowledged`, and today's `resolved` incidents so unreviewed auto-resolved pages are caught). Before running Step 2, call `list_alerts` on every returned incident (and `list_notes` on `resolved` incidents) so `monitor_id`, scope `group`/`tags`, `dedup_key`, and responder notes are available at skip time. Also scan recent messages and thread replies in `#ads-oncall-alerts-pd` (`C0CBTCD7YBT`), `#ads-oncall-alerts` (`C0C0XCX1G30`), and `#be-ads-oncall` (`C0C65K84TEY`) for Slack-only alerts, `Recovered:` cards, and human triage notes.

### 2. Skip resolved or duplicate alerts

- **`Recovered:` cards**: never triage or reply to a `Recovered:` card itself (see [Slack trigger rules](#slack-trigger-rules)). Attach it to its trigger card.
- **Resolved alerts** (`status` is `resolved` in PD, or a Slack-only Datadog alert has a matching `Recovered:` card and evaluates `OK`):
  - If the caller explicitly asked to explain that specific resolved alert, **keep** it for Step 3.
  - Otherwise, **skip** full investigation when either:
    1. **Human-reviewed**: a human responder already left a root-cause or mitigation note in PD (`list_notes`) or in the Slack thread (`#ads-oncall-alerts-pd`, `#ads-oncall-alerts`, or `#be-ads-oncall`) — this skip applies to all monitors, including the non-self-healing monitors in (2), because a human already triaged it; **or**
    2. **Unreviewed benign blip**: there is no human note/reply, **and** it was low-severity (`urgency: "low"` in PD or `Warn:` for Slack-only), **and** `(monitor_id, group)` fired only once across today's fetched alerts/cards (not flapping), **and** it did **not** trigger a non-self-healing monitor (`ads-slotting-events` / `ads-auction-result-events` publish failures or >1MB payload warnings, or Redis CPU saturation).
  - **Keep for Step 3 (`Noisy / self-resolved` or true failure category)**: all open alerts (including open PD incidents whose underlying Datadog monitor already cleared), plus any **unreviewed** resolved alert that fails (2) — namely unreviewed `urgency: "high"` (or Slack-only `Alert:`) pages, unreviewed monitors that flapped multiple times today, and unreviewed resolved alerts on the non-self-healing pricing-publish or Redis-capacity monitors above. In batch mode, list skipped resolved alerts on a single summary line.
- **Duplicate of an open incident**: if an alert targets the exact same Datadog `monitor_id` and scope group (or shares a PD `dedup_key`) as another open incident already in scope, skip redundant investigation and fold it into that incident in Step 5.

### 3. Classify root cause

Classify each active alert (or alert cluster) into one category based on telemetry. Use `Unknown` if evidence is insufficient.

| Category              | Signal                                                                  |
| --------------------- | ----------------------------------------------------------------------- |
| Deploy regression     | Error/latency change lines up with a recent deploy or setting change    |
| Latency / timeout     | p99 or deadline-exceeded spike (e.g. inference endpoint, Elasticsearch) |
| Error rate spike      | 5xx / exception rate up without a deploy                                |
| Downstream dependency | ES, SageMaker, Kafka lag, or another team's service degraded            |
| Infra / capacity      | Pod restarts, OOM, CPU throttling, scaling events                       |
| Noisy / self-resolved | Recovered on its own, no user impact                                    |

### 4. Investigate per category

Branch into [triage-rules.md](../references/triage-rules.md) for the candidate category (always run the deploy/setting change check alongside latency or error spikes before ruling out `Deploy regression`).

1. **Correlate telemetry in Datadog**: inspect the monitor state, underlying timeseries/scalar metrics around `[trigger_ts - 60m, now]`, APM span error/latency breakdowns and sample traces, error logs, and `get_change_stories` (`deployment`, `feature_flag`, `kubernetes`, `scale`, `crashloopbackoff`).
2. **Check recent code and config changes**: query recent merges to `Faire/backend` and `Faire/platform-configs` for the affected service via `cursor-github`, and check `#incidents` (`C03R1LUFK0R`) plus `#be-ads-oncall` (`C0C65K84TEY`) for active major incidents or ongoing rollouts.
3. **Verify real impact, not just the alert**: check ads slotted ratio (`faire.ads_slots.count`), realtime ad spend (`faire.ads.realtime_ad_spend_micro_usd`), model fallback rate (`usesFallbackPrediction`), parent `search-web` error rate, and request volume on the alerting slice (see [triage-rules.md § Real impact check](../references/triage-rules.md#real-impact-check)).

### 5. Group related alerts

Cluster open alerts that share a single root cause so the on-caller acts once per problem:

- **Same monitor** firing across multiple `region`, `surface`, `screen`, `platform`, or `retrieval_purpose` groups (match on `body.cef_details.event_class` or `monitor_id`).
- **Same time window** aligning with a single deploy, setting/XP ramp, or `#incidents` event.
- **Same dependency** cascading across funnel stages (for example, `inference-web` or Elasticsearch degradation triggering `[Retrieval/Ranking][Latency]` alongside `[Slotting][Outcome]`, or Flink `ads-pricing-merging-app` lag triggering both `[Kafka][Latency]` and missing-click-price alerts).

Skip grouping for single ad-hoc alerts with no related open alerts. Report proposed groups with PD incident links; never merge incidents in PagerDuty without human sign-off.

### 6. Recommend recovery

Select the minimal safe recovery action(s) supported by evidence: `wait`, `roll back`, `scale`, `change a setting`, `escalate to the owning team`, or `fix needed`. **Every action must include a direct link** (see [tools-reference.md § Link templates](../references/tools-reference.md#link-templates)).

| Action                      | When to recommend                                                                                                                                                                                                                                             | Link to include                                                                                           |
| --------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------- |
| **Wait**                    | Transient spike already recovering, low-volume slice with zero delivery/spend impact, or upstream fix already rolling out                                                                                                                                     | Datadog monitor status or recovery metric view                                                            |
| **Roll back**               | Onset aligns with a `ads-server`, `search`, or `inference` release                                                                                                                                                                                            | Release Tool service page + suspect GitHub PR/commit                                                      |
| **Change a setting**        | Onset aligns with a setting/XP ramp, shadow-scoring load spike, or Kafka consumer knob; recommend ads kill switches (`ENABLE_ADS_IN_SEARCH_260430`, `ENABLE_ADS_KILL_SWITCH_SURFACES`) **only** when material delivery or parent-search breakage is confirmed | Faire Admin setting URL + GitHub `*Setting.kt` definition                                                 |
| **Scale**                   | Confirmed CPU/memory pressure, replica ceiling, Redis/CRDB saturation, or sustained Kafka consumer lag                                                                                                                                                        | Datadog infra/streaming dashboard + `platform-configs` or `KafkaEventSettingsConfigurationModule.kt` link |
| **Escalate to owning team** | Root cause is in ML Platform (`inference-web` / SageMaker / ScyllaDB), Discovery Infra / Search (`search-web` / ES), Stream Processing (Flink), or Platform                                                                                                   | Owning team's PD policy/Slack channel + Datadog evidence link                                             |
| **Fix needed**              | Code defect, >1MB Kafka payload breach, or chronically noisy monitor threshold with no runtime lever                                                                                                                                                          | GitHub source or monitor `.tf` file + Datadog trace/log link                                              |

### 7. Output

Write the reply for an on-call engineer who reads it in Slack. Use the ASD-STE100 rules in [SKILL.md § Writing style](../SKILL.md#writing-style).

Format rules:

- Do not use tables. Slack does not show Markdown tables.
- Do not use code blocks (three backticks).
- Do not use the tilde character. Slack shows the text between two tildes as strikethrough. Write "approximately".
- Use inline code only for identifiers: monitor IDs, service, metric, setting, and file names. Do not put numbers, times, or percentages in inline code.
- Use one bullet for each evidence item. Give a label, one or two sentences, and one link.
- Give a maximum of 4 evidence bullets. Include only the data that proves the root cause and the real impact.
- Give times in the user's time zone, or ET if the zone is not known. Write the zone label one time for each time. Do not add the UTC time.
- Write Slack links as `<url|label>`. Do not show raw URLs.
- Keep the reply below 2,000 characters. Put the detailed numbers in the linked dashboards.

Use this structure, one block for each root-cause group. Do not send the text fence:

```text
*[<Category or Unknown>] <Alert or cluster title>*
<<monitor_url>|Monitor <monitor_id>> · <state and duration, for example "Warn for 1 minute, now OK"> · <<pd_incident_url>|PD #<number>> or "No PagerDuty incident"

*Root cause*
<One or two sentences. Give the cause and the real delivery, spend, or user impact. Write "Unknown" if the evidence does not show the cause.>

*Evidence*
• *<Label>*: <Finding in one or two sentences.> <<url>|<link label>>

*Recommended actions* (read-only, a human must approve)
1. *<Wait | Roll back | Scale | Change a setting | Escalate | Fix needed>*: <One instruction.> <<url>|<link label>>

*Confidence*: High | Medium | Low
*Check next*: <One sentence, or "None.">
```

Example evidence bullet:

```text
• *Slotting*: The 10-minute slotted ratio fell to 84% (12,176 of 14,496). It was 96% one hour before and 100% at 7:37 AM ET. <https://faire.datadoghq.com/monitors/344066691|Monitor 344066691>
```
