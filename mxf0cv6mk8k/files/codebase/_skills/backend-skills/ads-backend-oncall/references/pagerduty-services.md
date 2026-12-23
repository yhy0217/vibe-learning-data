# PagerDuty Services — Ads Backend

Discovered via `Pagerduty-mcp` (`browse_services`, `browse_teams`, `browse_escalation_policies`, `browse_schedules`, `browse_incidents`) and cross-checked against `Faire/platform-configs` (`infra/terraform/engineering/pagerduty/pillar_ads.tf` and `infra/terraform/ads/datadog-monitors/`).

## Services in scope

| Service         | Service ID | Datadog target           | What it covers                                                                                                                                                                                                                                                                                                                                                                    |
| --------------- | ---------- | ------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `ads-server`    | `PORMKDU`  | `@pagerduty-ads-server`  | Primary Ads backend on-call service: `ads-server-web` and `ads-server-worker` service/infra monitors (`infra/terraform/sox/ads/ads-server`) plus Ads Delivery and Advertiser Growth Datadog monitors across retrieval, ranking/inference calls, auction, slotting, GSP pricing, Kafka lag, CRDB `prod-ads-server`, Redis, and DynamoDB (`infra/terraform/ads/datadog-monitors/`). |
| `backend (Ads)` | `PGSLJ51`  | `@pagerduty-backend-ads` | Monolith `backend-web` critical endpoint error-rate monitors and `backend-worker` SQS job abort/delay and Kafka event-consumption delay monitors tagged `faire.oncall:ads` (`@TagProductArea(ProductArea.ADS)` in `Faire/backend`, managed in `infra/terraform/platform/datadog-monitors/backend-pillar`).                                                                        |

## Team, escalation policy, and schedules

- **Team**: `Pillar - Ads` (`PYKUBJ6`)
- **Escalation policy**: `Ads` (`P42CWU4`, 2 loops) — <https://faire.pagerduty.com/escalation_policies/P42CWU4>
  - **Level 1** (10m escalation delay):
    - `Pillar - Ads - Primary` (`PAPEKO9`) — <https://faire.pagerduty.com/schedules/PAPEKO9>
    - `Pillar - Ads - Shadow` (`PWDTJYJ`) — <https://faire.pagerduty.com/schedules/PWDTJYJ>
  - **Level 2** (30m escalation delay):
    - `Pillar - Ads - Secondary` (`PT45IJW`) — <https://faire.pagerduty.com/schedules/PT45IJW>
- **Rotation timezone**: `America/New_York` (weekly rotation; Terraform virtual start is Monday 10:00 ET).

## Out-of-scope Ads PagerDuty services (Data Science)

Do **not** triage these with `ads-backend-oncall`; they page `Data Science Ads` (`PDBL5BP`, team `PM6F59M`) and are handled by `data-oncall-ads` in `Faire/datascience`:

| Service                        | Service ID | Coverage                                          |
| ------------------------------ | ---------- | ------------------------------------------------- |
| `Airflow - Data Science - Ads` | `P42KD0K`  | Offline Airflow DAG task failures and SLA misses  |
| `Anomalo - Data Science - Ads` | `P9CMPZ3`  | Snowflake table freshness and data-quality checks |
| `Data Science - Ads Team`      | `PYU6VQ8`  | General Ads Data Science escalations              |

## Alert payload fields (`Datadog-production` -> `PORMKDU`)

Pull structured alert payloads via `browse_incidents` (`action: "list_alerts"`). Inbound Datadog alerts (`integration.summary: "Datadog-production"`, `PSTUQIZ` on `PORMKDU`) populate CEF fields as follows:

- **`body.cef_details.client_url`** (also `body.contexts[0].href`): full Datadog monitor status URL containing `monitors/<monitor_id>`, `group=<encoded_scope>`, `from_ts`, `to_ts`, and `event_id`.
- **`body.cef_details.event_class`**: uninterpolated monitor title template (for example `[Slotting][Outcome][Change] Large sudden drop in ads slotted ratio for {{platform.name}} {{screen.name}}`) — use this or `monitor_id` to group multi-slice alerts from the same monitor.
- **`body.details`** (mirrored at `body.cef_details.details`):
  - `title`: interpolated alert title with concrete group values.
  - `alert_priority`: Datadog priority (`P1`–`P5`, or `null` on shared module monitors).
  - `monitor_state`: `Triggered`, `Re-Triggered`, or `Warn`.
  - `event_id`: Datadog event ID.
  - `query`: exact Datadog monitor query expression.
  - `tags`: comma-separated monitor and scope tags (for example `env:production, faire.product_area:ads, oncall:ads, pillar:ads, platform:web, priority:p1, screen:homepage_home_feed, team:ads-delivery` or `severity:ads-sev2, topic:ads-pricing-merged-events`).
  - `body`: rendered monitor message including `Runbook:` Notion URLs, `Notify:` targets, managing Terraform path, and `Metric value:`.
- **`severity` & `body.cef_details.mutations`**: PagerDuty Event Orchestration on `PORMKDU` can mutate `severity` to `warning` (producing `Urgency: Low` incidents for warning/SEV2-tagged monitors while keeping `Urgency: High` for P1/critical pages).

## Slack channels and alert routing

- **`#ads-oncall-alerts-pd` (`C0CBTCD7YBT`)**: PagerDuty's native Slack connection (`pagerduty_slack_connection.ads` on team `PYKUBJ6`) posts incident cards for all lifecycle events on `PORMKDU` and `PGSLJ51`. Each card exposes the PD incident link (`https://faire.pagerduty.com/incidents/<id>`), `Urgency` (`High` / `Low`), `Service`, and `Triggered via: Datadog` monitor URL.
- **`#ads-oncall-alerts` (`C0C0XCX1G30`)**: Datadog's `@slack-ads-oncall-alerts` integration posts monitor transitions directly — including `Warn:`, `Recovered:`, and Slack-only monitors (such as NAM/EU ads latency headroom SLOs) that intentionally omit `@pagerduty-ads-server`.
- **`#be-ads-oncall` (`C0C65K84TEY`)**: Rotation handoff posts (linking the Ads On-Call Journal and Ads Observability Hub) and human triage/escalation threads.

## Unconfirmed items (TODOs)

- **TODO (`PGSLJ51` live alert payload)**: `PGSLJ51` (`backend (Ads)`) had 0 recent/historical incidents returned by `browse_incidents` when discovered. Its Datadog monitors (`@pagerduty-backend-ads`) use standard Datadog-to-PagerDuty CEF formatting, but confirm exact `integration.id` and `body.details` field parity once an incident triggers on `PGSLJ51`.
- **TODO (Event Orchestration & grouping rules)**: Alert `mutations` on `PORMKDU` show an event-orchestration rule (`source.id: "PORMKDU/service"`, `node_id: "10bd0d18"`) downgrading certain alerts to `severity: warning` (`Urgency: Low`). Confirm the exact orchestration rule conditions and whether PagerDuty intelligent/time-based alert grouping is enabled on `PORMKDU` and `PGSLJ51`.
- **TODO (Cross-pillar escalation boundaries)**: Some shared `search-web` and `inference-web` monitors page `Pillar - Discovery` (`PX8RPJO`) or ML Platform first rather than `PORMKDU` and are escalated into `#be-ads-oncall`. Document any additional partner PD service IDs commonly handed off to Ads backend on-call as they recur.
