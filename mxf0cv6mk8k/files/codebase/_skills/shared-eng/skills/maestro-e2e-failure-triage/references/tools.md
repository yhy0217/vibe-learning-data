# Tools

| Need                                        | Tool                                                                                                                                                                   |
| ------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Slack parent message                        | Slack MCP `slack_read_channel` (`latest`/`oldest` around parent `ts`). Parent post only                                                                                |
| PR author → Slack user                      | Slack MCP `slack_search_users` (username → display name → email → `<login>@faire.com`; always reply even if unconfirmed)                                               |
| Branch → PR → author                        | GitHub MCP `search_github_pull_requests` on the owning mobile repo                                                                                                     |
| List failed flows                           | Maestro MCP `get_cloud_run_status` (`include_flow_results: true`)                                                                                                      |
| Flow artifacts                              | Maestro MCP `describe_cloud_run` (`include_archive: true`). Download via JSON parser; never paste signed URLs into `curl`                                              |
| What this run executed                      | Artifact `commands.json` (not current disk YAML)                                                                                                                       |
| Expected steps / seed contract              | This app's test YAML root                                                                                                                                              |
| Smoke remaps                                | This app's `smoke/smoke.json` + smoke data template vs `tests/<dir>/data_template.json`                                                                                |
| Failure surface (native / mWeb)             | Failed-step hierarchy in the archive + this app's WebView screens ([mWeb surface](mweb-surface.md)) + the YAML step / subflow                                          |
| HTTP / crashes                              | Device log + `logs/maestro.log` (Android: `device-logcat.txt`; iOS: `logs/crash-report.txt` + simulator log)                                                           |
| Overrides                                   | This app's settings catalog; this run's overrides from `commands.json`                                                                                                 |
| Backend setting rollout                     | GitHub MCP against `Faire/backend` (`search_github_code`, `search_github_pull_requests`, `fetch_github_pull_request`)                                                  |
| Previous smoke upload                       | Slack MCP `slack_read_channel` on `#mobile-e2e-notification` (`latest` = this parent `ts`). Immediately prior same-platform, same-app smoke post. No Slack search      |
| Culprit commits (client regression only)    | `git log` / GitHub MCP on the owning mobile repo between previous smoke and this run                                                                                   |
| Duplicate Linear issue                      | Linear MCP `list_issues` on team **Mobile E2E** (open only; this app's title prefix + flow or crash signature first; reuse over create if ambiguous), then `get_issue` |
| Linear ticket                               | Linear MCP `save_issue` on team **Mobile E2E**. Always pass label `bug` plus the platform label (and Product Area when matched)                                        |
| Add affected flows to a reused crash ticket | Linear MCP `save_comment`                                                                                                                                              |
| Slack thread reply                          | Slack MCP `slack_send_message` with `thread_ts`                                                                                                                        |
| Crash alert (`main` only)                   | Slack MCP `slack_send_message` to the platform crash alert channel (no `thread_ts`), on-call group mention                                                             |

MCP tool names can differ by host. If a listed tool name is not exposed, use the same server's
equivalent tool (for example a GitHub MCP's `search_pull_requests` for `search_github_pull_requests`).
If no equivalent exists, that is an MCP failure: Slack-and-stop.
