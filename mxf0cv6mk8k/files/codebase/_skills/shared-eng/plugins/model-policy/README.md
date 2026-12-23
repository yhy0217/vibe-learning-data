# Model Policy

Plugin that routes subagents by task tier using Cognition's [FrontierCode 2.0](https://cognition.com/frontiercode) Pareto frontier for Cursor-pickable models.

- Philosophy: [Model Policy philosophy doc](https://app.notion.com/p/41e2efb5c25a81d6a330ccbc13230342)
- Source of truth: [`model-recommendations.json`](model-recommendations.json)

## Tiers

Recommended Cursor session model: `gpt-6.2-sol-high`. Cursor subagents run on the lowest fitting tier:

| Tier | Work                                                                                                | Model                             |
| ---- | --------------------------------------------------------------------------------------------------- | --------------------------------- |
| 1    | Research, code search/reads, commands/tests, edits with an already-specified change or pattern      | `claude-haiku-5-5-thinking-xhigh` |
| 2    | Well-scoped work needing engineering judgment: feature implementation, bug fixes, non-trivial tests | `gpt-6.2-sol-medium`              |
| 3    | Escalation only: retry after tier 2 fails                                                           | `gemini-4-neon-high`              |

Haiku XHigh is the lower-cost Tier 1 pick for work with a specified method. It scores 22.9% at $0.23 per FrontierCode task, compared with Sol Low's 33.1% at $0.40. Use Tier 2 when implementation needs judgment. Sol High scores 39.7% at $0.88, compared with Sol Medium's 38.3% at $0.69. These are benchmark costs, not Faire Cursor bills.

Tier 3 is the highest automatic tier; failure at tier 3 is reported to the user. Agents never pick `claude-fable-*` (`last-resort` in `model-recommendations.json`) unless the user explicitly asks for it.

The dashboard's `avoid` list in [`model-recommendations.json`](model-recommendations.json) explains which Cursor subagent picks give poor value on FrontierCode. It does not change routing or block a model the user requests.

## Cursor Project workers

A Project coordinator starts top-level cloud workers with CreateAgent, which has its own `model` list (`cursorWorkerModels`) and by default omits `model`. The skill gives Cursor subagents and workers the same tier defaults. The coordinator copies these picks into each worker kickoff because workers may not load team plugins. The `subagentStart` hook checks model names, not task difficulty, and does not see CreateAgent launches. Projects run as cloud agents, which skip hooks, so the launch hook does not cover CreateAgent.

## Components

| Component      | File                           | Effect                                                                                                                                                        |
| -------------- | ------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Hook           | `hooks/cursor-hooks.json`      | Cursor `subagentStart` hook that logs off-policy subagent models, and `preToolUse` hook on `Task` that denies a blank `model`.                                |
| Hook           | `hooks/claude-hooks.json`      | Claude Code `SessionStart` hook that prints the rule's body, and `PreToolUse` hook on `Agent` and MCP `start_thread` that denies a blank `model` or `effort`. |
| Rule           | `rules/model-policy.mdc`       | Always-on pointer to the skill for every launch, for Cursor and (through the hook) Claude Code.                                                               |
| Skill          | `skills/model-policy/SKILL.md` | Compact tier table, escalation, and Fable rules.                                                                                                              |
| Refresh script | `scripts/refresh_frontier.py`  | Updates `frontierSnapshot` from FrontierCode 2.0 and prints a drift report.                                                                                   |

Notes for maintainers:

- The plugin never overrides the chat model picker.
- The skill holds all the guidance. Agents did not load it reliably from its description, so the rule points to it. Cursor loads the rule; the Claude Code `SessionStart` hook prints the rule's body (no matcher, so also after resume, `/clear` and compaction). The text names no tools, so it fits both hosts.
- Keep the rule's frontmatter valid YAML: unquoted `alwaysApply: true`, no `environments` or `disabled-environments` key. Otherwise Projects can drop it. A Project keeps its plugin version, so test a rule change in a new Project.
- Claude picks come from `roles[].claudeCode`: `alias` for the Agent tool, `modelId` for `start_thread`, which rejects aliases.
- Each manifest names its own hook file. There is no `hooks/hooks.json`, which both hosts would load.

Both hooks run `scripts/enforce_launch_model.py`. It denies a blank `model` (and `effort` in Claude Code) and points to the skill. It replaces `__default__` with the tool's default and passes any other value. Exempt: Claude Code forks and `web-fetch`, and Cursor `Task` calls with `resume`. It fails open. Cursor cloud agents skip hooks.

The launch hook also sends one OTLP log record per checked launch to `https://otel-http.api.staging.faire.dev/v1/logs`, so Datadog can count launches and model picks. Claude Code's own OTEL hides MCP tool names and arguments, so this is the only source for `start_thread` picks. Claude Code records use `service.name` `claude-code` and Cursor records use `cursor`; both have `logger.name` `model_policy.launch`. The record holds only these fields:

| Field                                                 | Value                                                     |
| ----------------------------------------------------- | --------------------------------------------------------- |
| `tool.name`                                           | `Agent`, the full `start_thread` MCP tool name, or `Task` |
| `model_policy.decision`                               | `allow`, `deny`, or `rewrite` (`__default__` replaced)    |
| `model_policy.missing`                                | The blank required fields, such as `model,effort`         |
| `model_policy.model.in`, `model_policy.effort.in`     | The values the agent passed, or `(unset)`                 |
| `model_policy.model.out`, `model_policy.effort.out`   | On `rewrite`, the values the tool runs with, or `(unset)` |
| `model_policy.subagent_type`                          | Claude Code `Agent` only                                  |
| `model_policy.parent_model`, `model_policy.resume`    | Cursor only                                               |
| `session.id`, `tool.use_id`, `cursor.conversation.id` | Ids to join with the host's own events                    |
| `faire.projects_session`                              | `1` in a Claude Projects session                          |
| `model_policy.host`, `faire.hook.version`             | `claude` or `cursor`, and the plugin version              |

It never sends the prompt, description, title, or other tool arguments. curl posts the record in the background and the hook does not wait for it. Set `MODEL_POLICY_OTEL_ENDPOINT` to another URL, or to an empty string to turn it off.

## Rollout

Import this repo as a team marketplace (Dashboard → Plugins & MCPs → Add Marketplace → Import from Repo), enable Auto Refresh (re-indexes pushes to `main` at most every 10 minutes), and pick an access mode: `Default Off` (opt-in), `Default On` (opt-out), or `Required`.

## Weekly refresh

See [`WEEKLY_REFRESH.md`](WEEKLY_REFRESH.md) for the refresh workflow, pick-change criteria, and dev portal mirroring.

## Off-policy log

Off-policy launches append one JSON line to `~/.cursor/model-policy/off-policy.jsonl` (override with `MODEL_POLICY_LOG`) with user, subagent type/model, expected tier models, and the first 200 chars of the task.

## Test

```bash
python3 scripts/render.py --check
python3 -m unittest discover -s tests
```
