# Faire PR Operations

Claude Code plugin: standard steps that should run whenever Claude creates or updates a pull request.

> Renamed from `claude-pr-operations` in 2.0.0: current Claude Code reserves plugin names that start with `claude-`. Reinstall it as `faire-pr-operations@faire-shared-eng`.

## What It Does

Provides skills that run alongside Claude-authored PR changes. Today the only operation is applying a `claude` label to any PR that Claude generates or updates, so Claude-authored PRs are identifiable in the GitHub UI, PR inbox, and downstream tooling.

## Available Skills

### create-pr

Run immediately after Claude creates or updates a PR. Adds the `claude` label (creating it in the repo if missing).

**Use when:**

- Claude has just run `gh pr create`
- Claude has just run `gh pr edit` or otherwise pushed an update to an existing PR
- Any other flow where Claude authors or mutates a PR

See [skills/create-pr/SKILL.md](skills/create-pr/SKILL.md) for full documentation.

## Setup

### Claude Code — local development

```text
claude --plugin-dir ./plugins/faire-pr-operations
```

Then use:

```text
/faire-pr-operations:create-pr
```

After changes, reload plugins as needed (`/reload-plugins`).
