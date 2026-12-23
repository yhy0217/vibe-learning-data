# AI tool configuration files

This folder contains AI tool configuration files that are distributed via IT to Faire employee laptops.
These files live here so that IT can pull them via GitHub in their automated tooling.

## claude/managed-settings

> **⚠️ Note:** Claude Code hooks and config are distributed via MDM (mobile device management) for employee laptops, and via `settings.json` for Claude Cloud BYOC environments. This file (`managed-settings.json`) acts as the canonical reference for hook content — but changes must be applied in **three places**:
>
> 1. Both mobileconfig profiles in [`it-cpe-fleet`](https://github.com/Faire/it-cpe-fleet/tree/main/lib/macos/profiles/com.anthropic.claudecode) (for employee laptops)
> 2. [`templates/claude-byoc/settings.json`](https://github.com/Faire/crafting-terraform/blob/main/templates/claude-byoc/settings.json) in `crafting-terraform` (for Claude Cloud BYOC sessions)
> 3. This file, to keep it in sync as a reference

This file is for Claude Code. More details can be found [in the claude settings files docs](https://code.claude.com/docs/en/settings#settings-files)

This file gets synced to `/Library/Application Support/ClaudeCode/managed-settings.json` on macOS devices.

### MDM-managed files in `it-cpe-fleet`

Claude Code config is split across two mobileconfig profiles in [`lib/macos/profiles/com.anthropic.claudecode/`](https://github.com/Faire/it-cpe-fleet/tree/main/lib/macos/profiles/com.anthropic.claudecode):

| File                                                                                                                                                         | Audience                                | Purpose                                                                                                                              |
| ------------------------------------------------------------------------------------------------------------------------------------------------------------ | --------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------ |
| [`ai-amplified.mobileconfig`](https://github.com/Faire/it-cpe-fleet/blob/main/lib/macos/profiles/com.anthropic.claudecode/ai-amplified.mobileconfig)         | ~50 engineers in the "AI Amplified" pod | Full config: sandbox settings, OTLP telemetry (Datadog), ai-tracking hooks, company announcements. No `availableModels` restriction. |
| [`available-models.mobileconfig`](https://github.com/Faire/it-cpe-fleet/blob/main/lib/macos/profiles/com.anthropic.claudecode/available-models.mobileconfig) | All other Faire engineers               | Same as above but with an `availableModels` allowlist restricting which Claude models are accessible.                                |

Both files contain the same set of ai-tracking hooks (`PostToolUse`, `SubagentStart`, `UserPromptExpansion`, `SessionStart`, `SessionEnd`, `Stop`). When adding or modifying hooks, update both files.

## cursor/hooks.json

### NOTE! Cursor hooks have been moved to Cursor's dashboard config, so that they apply to cloud agents as well. This file is now empty

This file is for Cursor and is specific for managing hooks. More details can be found [in the cursor hook config docs](https://cursor.com/docs/agent/hooks#configuration)

This file gets syncved to `/Library/Application Support/Cursor/hooks.json` on macOS devices

### Cursor team hook: Data Agent context reads

The team hook lives only in the Cursor dashboard (Settings > Hooks, admin access), so it is not in git. [`cursor/data-agent-context-reads.sh`](cursor/data-agent-context-reads.sh) is the reference copy. It needs only `sh`, `jq`, and `curl`, not `faire` or `python3`, so it works on cloud VMs, remote dev machines and laptops without triggering macOS Xcode tools prompts. The same script also handles Claude Code's `PostToolUse` payload (see [Claude Code variant](#claude-code-variant-of-the-context-read-hook)).

**What an admin pastes.** Create one `postToolUse` command hook in the dashboard and paste the full contents of `cursor/data-agent-context-reads.sh` as its script. There are no other settings: dashboard hooks take no `matcher` or `timeout`, and the script does its own filtering.

**What it does.**

- Runs on every tool call, but exits in about 2 ms unless the payload names `Read`, `Grep`, `Glob` or `Shell` and mentions `context/` or `semantic_layer/`. Only then does it run `jq` and `curl`.
- Matches a context path when it is absolute and sits inside a checkout whose path contains `data-agent` or `data_agent_repo` (the workspace, a clone, or the plugin cache `~/.cache/data_agent_repo`), or when it is relative and the workspace or `cwd` is such a checkout. `src/context/` in another repo does not match. The same pattern as [data-agent #1077](https://github.com/Faire/data-agent/pull/1077).
- Sends one OTLP log row per path to `$FAIRE_OTEL_ENDPOINT` (default `https://otel-http.api.staging.faire.dev/v1/logs`, the endpoint the `beforeSubmitPrompt` team hook uses; staging default for now, switching to prod once Troy Tao confirms the prod endpoint). Rows land in `raw.telemetry.cursor_telemetry` with `origin=hooks`, `source=dataAgentContextRead` and body `data_agent.context_read`.
- Always prints nothing and exits 0, with a hard 2 second total timeout (`curl --max-time 2`). Errors are swallowed. No secrets or tokens are involved. Set `DATA_AGENT_CONTEXT_READS_DISABLED=1` to turn it off.
- Row attributes: `cursor.conversation.id`, `cursor.generation.id`, `cursor.tool_call.id`, `cursor.tool.name`, `cursor.model`, `user.email`, `data_agent.context.path` (repo-relative), `data_agent.checkout` (`repo` or `plugin_cache`), `data_agent.client` (`cursor` or `claude_code`), `user.name` (`$USER`), `data_agent.surface` (`$DATA_AGENT_SURFACE`, else `other`). Resource attributes include `cursor.hook.origin=team` and `cursor.surface` (`cloud_agent` or `desktop`). No file text or command text is sent.

**Double counting with data-agent #1077.** Inside data-agent cloud agents, that repo's own `stop` hook also sends these rows (`cursor.hook.origin=project`, with Slack domain and thread). Both rows carry the same `cursor.tool_call.id` and `data_agent.context.path`. The reporting view must dedupe on `(tool_call_id, context_path)` and prefer the `project` row, which has more attributes. Filter on `cursor.hook.origin` to separate the two sources.

**Limits.**

- A `Grep` or `Glob` on a bare directory such as `context/` has no file name and is not matched, same as #1077.
- Hooks do not run during a cloud agent's early read-only turns.
- Team hooks run in cloud agents on Enterprise plans, and miss some conversations.
- Reads by tools other than `Read`, `Grep`, `Glob` and `Shell` (for example MCP tools) are not seen.
- The hook is not active until an admin adds it, and an edit in the dashboard syncs to machines about every 30 minutes.

Snowflake query ids are not tracked by hooks; they come from the SQL `agent_tag` comment.

#### Claude Code variant of the context-read hook

Claude Code receives this hook directly from the `data-agent` plugin (`plugins/data-agent/hooks/hooks.json` running `${CLAUDE_PLUGIN_ROOT}/scripts/data-agent-context-reads.sh`), not from Claude managed settings or MDM. The bundled script is identical to `cursor/data-agent-context-reads.sh`.

The script reads Claude Code's `PostToolUse` payload (`session_id`, `tool_name` of `Read`, `Grep`, `Glob` or `Bash`, `tool_input`, `tool_use_id`, `cwd`), takes the session id from `session_id` (or `CLAUDE_CODE_SESSION_ID`), and writes the same OTLP rows as the Cursor hook. Split the two clients on `data_agent.client` (`cursor` or `claude_code`) or on resource `cursor.hook.origin` (`team` or `claude_plugin`). The row's `cursor.conversation.id` holds the Claude session id, and `cursor.surface` is `claude_code`. Claude payloads carry no email, so `user.name` (`$USER`) identifies the person. The script exits 0 with no output and a hard 2 second total timeout (`curl --max-time 2`) in both clients, and `DATA_AGENT_CONTEXT_READS_DISABLED=1` turns it off.

Tests: `sh ai-configurations/tests/test-data-agent-context-reads.sh` runs Cursor and Claude sample payloads against a local HTTP receiver and checks that the plugin copy and hook manifests stay in sync. Both Cursor and Claude paths are covered, including plugin-cache paths, repeated `context/` segments, `Bash` commands, JSON-encoded `tool_input`, the `CLAUDE_CODE_SESSION_ID` fallback, the disable variable, and payloads that must post nothing.

## Config distribution

These configs are distributed to all employee machines via Managed Software Center.

### Remote dev

The configs are also added to all remote dev machines via the [template files in crafting-terraform](https://github.com/Faire/crafting-terraform/blob/main/templates/common/ai_hooks_config.yaml#L6)
The configs are also added to Samurai via [a specific template file](https://github.com/Faire/crafting-terraform/blob/main/templates/common/samurai_ai_hooks_config.yaml)

### Claude Cloud BYOC

Claude Cloud BYOC sessions use [`templates/claude-byoc/settings.json`](https://github.com/Faire/crafting-terraform/blob/main/templates/claude-byoc/settings.json) in `crafting-terraform`. This file is loaded directly by the Claude runner on each session — no MDM involved. The BYOC daemon pulls the latest `crafting-terraform` before starting each session, so changes here take effect on the next session without a snapshot rebuild.

### Keeping configs in sync

Whenever hooks are added or modified, update all three locations:

- Both mobileconfig profiles in `it-cpe-fleet` (laptop MDM)
- `templates/claude-byoc/settings.json` in `crafting-terraform` (BYOC)
- `claude/managed-settings.json` here (reference copy)
