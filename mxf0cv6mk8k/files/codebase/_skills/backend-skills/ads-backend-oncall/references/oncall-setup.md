# Oncall Setup — Ads Backend

**Automations:** Do not run any step in this file. If a tool fails, report `Unknown (<tool> unavailable)` and continue.

Reactive troubleshooting guide. Use **only** when an MCP tool call fails with an authentication, connection, or missing-namespace error, or when the user explicitly asks to `"check my oncall env"`.

## Required MCP servers

| MCP namespace   | Used for                                                                                                                                                  | Graceful fallback during an active page                                                                                                                                                                                                         |
| --------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `Pagerduty-mcp` | Fetching incident state, alert CEF payloads, notes, related incidents, and on-call schedules (`PORMKDU`, `PGSLJ51`)                                       | Read `#ads-oncall-alerts-pd` (`C0CBTCD7YBT`) in Slack to get incident status, urgency, and the `Triggered via:` Datadog URL; note PD MCP was unavailable.                                                                                       |
| `Datadog`       | Monitor state, metrics, APM spans/traces, error logs, and change/deploy tracking (`faire.datadoghq.com`)                                                  | **Core requirement for root-cause verification.** If unavailable, extract whatever query/metric snapshot is in the PD/Slack payload, check GitHub merges, report root cause as `Unknown (Datadog MCP unavailable)`, and fix Datadog auth below. |
| `Slack`         | Reading `#ads-oncall-alerts-pd` (`C0CBTCD7YBT`), `#ads-oncall-alerts` (`C0C0XCX1G30`), `#be-ads-oncall` (`C0C65K84TEY`), and `#incidents` (`C03R1LUFK0R`) | Triage directly from PagerDuty (`Pagerduty-mcp`) + Datadog + GitHub; note Slack context was not checked.                                                                                                                                        |
| `cursor-github` | Listing recent merges, diffs between deploy SHAs, and PR authors in `Faire/backend` and `Faire/platform-configs`                                          | Use read-only `gh` CLI (`gh pr list`, `gh api`) or `git fetch origin main && git log` in the local repo checkout.                                                                                                                               |

_(Optional)_ **`Notion`**: useful only when reading a linked team runbook referenced in `body.details.body`; never required to complete triage.

## Fixing a missing or unauthenticated MCP server

### 1. PagerDuty (`Pagerduty-mcp`)

- **Do not inspect plugin `mcp.json` upfront.** In Cursor, Team MCP / plugin settings inject the token at runtime, so an on-disk placeholder like `Token ${PAGERDUTY_API_TOKEN}` does **not** mean PagerDuty is unconfigured. Treat it as unconfigured **only** if a live `browse_incidents` or `browse_services` call fails with an authentication error or `namespaceStatus: "needsAuth"`.
- **To fix authentication**:
  1. Generate a personal User API Token in PagerDuty: **My Profile -> User Settings -> Create API User Token** (store a copy in 1Password; never commit or paste tokens into repo files or chat).
  2. Configure the token:
     - **Cursor Desktop**: add the token in **Cursor Settings -> Tools & MCP -> PagerDuty** (or replace `${PAGERDUTY_API_TOKEN}` under `headers.Authorization` in the plugin `mcp.json` using the `Token <api_token>` format), then open the Command Palette (`Cmd+Shift+P` on macOS / `Ctrl+Shift+P` on Linux/Windows) and run **Developer: Reload Window**.
     - **Cursor Cloud Agents**: add `PAGERDUTY_API_TOKEN` in **Cursor Dashboard -> Cloud Agents -> Secrets**.

### 2. Datadog (`Datadog`)

- If `GetDynamicTools` shows `namespaceStatus: "needsAuth"` or a call returns an auth error:
  1. Call `mcp_auth` on namespace `Datadog` (or click **Connect / Authenticate** in **Cursor Settings -> Tools & MCP -> Datadog**).
  2. Ensure the active Datadog organization is Faire (`faire.datadoghq.com`, site `datadoghq.com`). If pointed at the wrong org/domain, run `/ddconfig` from the Datadog plugin.

### 3. Slack (`Slack`)

- Slack uses OAuth per user:
  1. If `namespaceStatus` is `"needsAuth"` or calls fail with auth errors, call `mcp_auth` on namespace `Slack` or reconnect Slack in **Cursor Settings -> Tools & MCP** (or the Cursor Integrations dashboard).
  2. If `slack_read_channel` returns `channel_not_found` on a private channel, confirm your Slack account has joined the channel (`#ads-oncall-alerts-pd` `C0CBTCD7YBT`, `#ads-oncall-alerts` `C0C0XCX1G30`, `#be-ads-oncall` `C0C65K84TEY`).

### 4. GitHub (`cursor-github` / `gh`)

- `cursor-github` uses your Cursor GitHub connection. If unavailable, reconnect GitHub in the Cursor Dashboard -> Integrations, or verify the local read-only CLI fallback with `gh auth status`.

## Proactive verification (`"check my oncall env"`)

Run these four minimal read-only checks **only** when the user explicitly asks to verify their setup:

1. **PagerDuty**: `browse_services` with `{"request": {"action": "list", "team_ids": ["PYKUBJ6"], "limit": 5}}` (expect `PORMKDU` and `PGSLJ51`).
2. **Datadog**: `search_datadog_monitors` with `{"query": "notification:pagerduty-ads-server", "max_tokens": 1000, "telemetry": {"intent": "Verify Datadog MCP connectivity for Ads backend oncall"}}`.
3. **Slack**: `slack_read_channel` with `{"channel_id": "C0CBTCD7YBT", "limit": 1, "response_format": "concise"}`.
4. **GitHub**: `list_commits` with `{"owner": "Faire", "repo": "backend", "sha": "main", "path": "ads-server", "per_page": 1}`.
