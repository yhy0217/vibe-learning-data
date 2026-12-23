# PR Review — Claude Code Context

---

## Plugin Version Management

Bump **`version`** in both **`plugins/pr-review/.claude-plugin/plugin.json`** and **`plugins/pr-review/.cursor-plugin/plugin.json`**, and the **`pr-review`** row in **`.claude-plugin/marketplace.json`** / **`.cursor-plugin/marketplace.json`**, **once per ship-worthy change** to plugin source (skills, SKILL.md, hooks, etc.). Keep all four values identical. If the branch already has that bump staged for the same change, **do not increment again**. CI gates merge — see `plugins/agent-plugins/skills/agent-plugin-maintenance/SKILL.md`.

Hook configs: **`hooks/claude-hooks.json`** / **`hooks/cursor-hooks.json`**; shared **`guard-submit-review.sh`**, **`validate-shell.sh`**. See **`AGENTS.md`**.
