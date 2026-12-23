# Catalog Growth Pod (cg-pod)

A shared plugin for all Catalog Growth engineers to contribute and distribute common frontend and backend skills, prompts, and AI workflows across Claude Code and Cursor.

## Contents

### Skills

- **cg-bug-triage** — engineer-assisted Needs Triage / Pulse bug triage with Notion process docs, tracker adapter (Jira today), interactive option questions at decision gates, and approve-before-write.

### Adding more

- `skills/<skill-name>/SKILL.md` for repeatable frontend or backend agent workflows.
- `prompts/<prompt-name>.md` for reusable engineering prompts.
- Document cross-cutting AI workflows in this README or a bundled skill.

## Installation

### Claude Code

```text
/plugin marketplace add faire/shared-eng
/plugin install cg-pod@faire-shared-eng
/reload-plugins
```

### Cursor

```text
/add-plugin cg-pod
```

## Adding a Skill

1. Create `skills/<skill-name>/SKILL.md`.
2. Bump the plugin version in both manifests and marketplace entries.
3. Document the skill here.
4. Run `cd plugin-testing && uv run python validate_plugin.py --repo-root .. plugins/cg-pod`.
