# Self-Reflect

Extracts actionable learnings from session transcripts capturing corrections, self-corrections, and workflow discoveries that help future agents avoid repeated mistakes.

## What It Does

Analyzes completed agent-user session transcripts to capture:

- **User corrections** — the user told the agent it was wrong
- **Agent self-corrections** — the agent caught its own mistake
- **Workflow discoveries** — non-obvious sequences of steps
- **Environment gotchas** — setup or platform issues that cost debugging time

Learnings are deduplicated against existing skills and output as structured drafts ready for downstream application.

## Available Skills

### session-reflect

Structured 4-phase workflow that scans a session transcript, extracts candidate learnings, deduplicates against existing skills, and drafts skill updates or new skills.

**Use when:**

- A coding session ends and you want to capture learnings
- The user says "reflect on this session", "extract learnings", "what did we learn"
- The user says "update skills from this session" or "create skill from this conversation"
- The user says "self-reflect", "session learnings", or "continual learning"

See [skills/session-reflect/SKILL.md](skills/session-reflect/SKILL.md) for full documentation.

## Available Agents

### self-improve

Applies the structured YAML output from `session-reflect` as file changes. Validates proposed changes, writes new or updated SKILL.md files, bumps plugin versions when needed, and stages everything with `git add`.

Does **not** commit or create PRs — that is the caller's responsibility (user, Samurai, or a future hook).

See [agents/self-improve.md](agents/self-improve.md) for full documentation.

## Usage

**Manual invocation** — two steps in the chat:

1. `Reflect on this session` — session-reflect skill extracts learnings, produces YAML output
2. `Apply these learnings` — self-improve subagent validates and writes the changes, stages with `git add`

Then commit and create a PR as you normally would.

## Architecture

```text
Skill (suggest) → Subagent (apply) → User/Framework (commit + PR)
```

Three layers, three responsibilities:

- **Skill** = suggest changes (structured YAML output, no side effects)
- **Subagent** = apply changes (validate, write files, `git add`)
- **Commit + PR** = independent (user, Samurai framework, or a future stop hook)

## Plugin Structure

```text
plugins/self-reflect/
├── .claude-plugin/
│   └── plugin.json
├── .cursor-plugin/
│   └── plugin.json
├── agents/
│   └── self-improve.md
├── skills/
│   └── session-reflect/
│       └── SKILL.md
├── AGENTS.md
├── CLAUDE.md
└── README.md
```

## Setup

### Claude Code Plugin Installation

```text
/plugin marketplace add faire/shared-eng
# or: /plugin marketplace add git@github.com:Faire/shared-eng.git
/plugin install self-reflect@faire-shared-eng
/reload-plugins
```

### Cursor Plugin Installation

```text
/add-plugin self-reflect
```

## Validation

```bash
cd plugin-testing
uv sync
uv run python validate_plugin.py --repo-root .. plugins/self-reflect
```
