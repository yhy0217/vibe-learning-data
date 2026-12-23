# PR Review — Agent Context

---

## Plugin Version Management

When you **introduce a user-visible plugin change** (skills, SKILL.md, hooks under `plugins/pr-review/`, or anything that should ship as a new plugin revision), bump **`version`** once for that change: keep **`plugins/pr-review/.claude-plugin/plugin.json`**, **`plugins/pr-review/.cursor-plugin/plugin.json`**, and the **`pr-review`** entry in **`.cursor-plugin/marketplace.json`** / **`.claude-plugin/marketplace.json`** on the **same** semver. CI gates merge — see `plugins/agent-plugins/skills/agent-plugin-maintenance/SKILL.md`.

If **`git diff --cached`** (or the PR you are extending) **already** bumped those four places for this work, **do not bump again**; only align other edits with the version already staged.

---

## Hooks (Claude Code vs Cursor)

Hook **configs** are split by host (`hooks/claude-hooks.json`, `hooks/cursor-hooks.json`). Shared **logic** lives in **`guard-submit-review.sh`** (stdin = command line; exit 0 + stdout reason when `submit-review.py` is invoked) and **`validate-shell.sh`** (stdin = command line; exit 0 when `allowed-commands.json` matches). **`claude-*.sh`** / **`cursor-before-shell.sh`** own hook JSON parsing and response shapes.

Claude Code substitutes **`${CLAUDE_PLUGIN_ROOT}`** into `command` as raw text, unquoted, before the shell runs it. The desktop app installs plugins under `~/Library/Application Support/…`, so always wrap the path in double quotes (`"\"${CLAUDE_PLUGIN_ROOT}/hooks/x.sh\""` in JSON); unquoted, the path splits at the space and the hook exits 127.

| Hook file  | Event                      | Command                            | Role                                                                                                                                |
| ---------- | -------------------------- | ---------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------- |
| **Claude** | `PreToolUse` (Bash)        | **`claude-pre-tool-use.sh`**       | Claude JSON framing → **`guard-submit-review.sh`** → `hookSpecificOutput` **ask** when `submit-review.py` is invoked.               |
| **Claude** | `PermissionRequest` (Bash) | **`claude-permission-request.sh`** | Extract `tool_input.command` → **`validate-shell.sh`** (exit 0 = allow) → Claude **`hookSpecificOutput` allow** JSON.               |
| **Claude** | `PermissionRequest` (Read) | _inline in `claude-hooks.json`_    | `jq` prefix match: allow reads under **`${CLAUDE_PLUGIN_ROOT}/`**, otherwise print nothing and exit 0 (normal prompt).              |
| **Cursor** | `beforeShellExecution`     | **`cursor-before-shell.sh`**       | Submit **ask** JSON via **`guard-submit-review.sh`**; else command → **`validate-shell.sh`** → Cursor **`permission: allow`** JSON. |
| **Cursor** | `beforeReadFile`           | _inline in `cursor-hooks.json`_    | Allow reads of bundled `pr-review` paths (`skills`, `hooks`, `scripts`, plugin manifests).                                          |

**`allowed-tools` in skills** is best-effort across clients; **hook allowlists** are the intended source of truth for “do not over-prompt on known-good shell commands.”

Bundled reference files use **paths relative to each skill directory** (e.g. `references/conventions-index.md`). Shell invocations may still use **`${CLAUDE_SKILL_DIR}`** / **`${CLAUDE_PLUGIN_ROOT}`** where the host substitutes them so **`allowed-commands.json`** regexes keep matching.
