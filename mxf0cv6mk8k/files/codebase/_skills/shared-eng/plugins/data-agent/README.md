# Data Agent plugin

Opt-in agent skills for Data Agent. Platform skills (eval, context-build, etc.) live in the [data-agent](https://github.com/Faire/data-agent) repo under `.claude/skills/`. Install this plugin to get Faire data context for a question, or to extract data questions from session logs.

## Skills

| Skill                                 | Use when                                                                                                                        |
| ------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------- |
| `data-agent`                          | A data or SQL question: sync `Faire/data-agent` and use its curated context. Lightweight, loaded automatically                  |
| `data-agent-share-session-log`        | Send this chat's full session log (keys and tokens removed) to the Data Agent team: `/data-agent-share-session-log`             |
| `data-questions-extract-from-ai-logs` | Index Cursor + Claude session logs; agent writes monthly data-question briefs under `/tmp/data-questions-extract-from-ai-logs/` |

## Install

### Cursor

```text
/add-plugin data-agent
```

### Claude Code

```text
/plugin marketplace add faire/shared-eng
/plugin install data-agent@faire-shared-eng
/reload-plugins
```

## Ask

```text
/data-agent: What was ads spend last week?
```

The first run sparse-clones `config/` and `context/` from `Faire/data-agent` into `~/.cache/data_agent_repo`. Later runs reuse that checkout and refresh it about once a day. Use it as context.

If the clone fails (for example, a cloud agent whose environment doesn't list `github.com/Faire/data-agent` in `repositoryDependencies`), the script prints `data_agent_clone_failed=1` and the skill reads the same files through the GitHub MCP instead.

## Sync events

Each run of `data_agent_repo_setup.sh` prints `data_agent_sync=<outcome>` and appends one JSON line to `~/.ai-tracking/data-agent/sync-events.jsonl`:

```json
{
  "event": "data_agent_sync",
  "ts": "2026-11-25T18:00:00Z",
  "outcome": "cached",
  "host": "cursor-cloud",
  "ai_tool": "cursor",
  "session_id": "bc-…",
  "ctx_sha": "3e1f9a0c7b2d",
  "plugin_version": "0.7.0"
}
```

| Field        | Values                                                                                 |
| ------------ | -------------------------------------------------------------------------------------- |
| `outcome`    | `cloned`, `refreshed`, `cached`, `stale` (fetch failed, old copy used), `clone_failed` |
| `host`       | `cursor-cloud` (Cursor conversation id starts with `bc-`), else `local`                |
| `ai_tool`    | `cursor`, `claude`, or `unknown`                                                       |
| `session_id` | `CURSOR_CONVERSATION_ID`, else `CLAUDE_CODE_SESSION_ID`, else empty                    |
| `ctx_sha`    | First 12 characters of the cache's `HEAD` commit, empty on `clone_failed`              |

The event has no prompt, SQL, or file text. It stays a local log until `faire ai-tracking` picks it up.

On success the script also prints `data_agent_sha=<12-char commit>` and `data_agent_session=<id>`.

## Query attribution

For ad-hoc queries that answer a question, the skill ends the SQL with one `agent_tag` comment that carries the usual keys plus `ctx_sha` (context commit), `ctx` (context files) and `domain`. Snowflake keeps the comment in `query_history.query_text`, so each query can be traced to the exact context it used. Answers link context files pinned to that commit.

## Session-log harvest

From any workspace with the plugin installed:

```bash
python3 ${SKILL_DIR}/scripts/index_session_logs.py --after 2026-01-01
```

Optional flags: `--include-harness`. Agent-side: `--refresh YYYY-MM`. Notion push requires user approval (AskQuestion) unless they already asked to push.

## Share this session

```text
/data-agent-share-session-log
```

Reads the on-disk log (keys and tokens removed), asks once, then uploads to Notion with a short bullet summary of issues from the session (tools failing, missing access, and similar), or gives a local zip to drag into Slack. Shows a Slack paste with the link.

## Telemetry hook (Claude Code)

`hooks/hooks.json` registers a Claude Code `PostToolUse` hook on `Read|Grep|Glob|Bash` that runs `scripts/data-agent-context-reads.sh` (`jq` + `curl`, 2 second total timeout, always exits 0). It logs Data Agent context-file reads (`context/` and `semantic_layer/`) to Faire's OTel collector (`cursor.hook.origin=claude_plugin`, `data_agent.client=claude_code`). Set `DATA_AGENT_CONTEXT_READS_DISABLED=1` to disable it.

`.claude-plugin/plugin.json` omits the `hooks` field so Claude Code discovers `hooks/hooks.json` automatically. `.cursor-plugin/plugin.json` points `hooks` at `hooks/cursor-hooks.json` (an empty hooks config) so Cursor does not load `hooks/hooks.json`; Cursor gets the same script via the Cursor team dashboard hook (`ai-configurations/cursor/data-agent-context-reads.sh`).
