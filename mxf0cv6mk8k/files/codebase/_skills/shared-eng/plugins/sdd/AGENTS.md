# SDD — Agent Context

See [README.md](./README.md) for full SDD documentation (what it does, skills, state tracking, design principles).

---

## Invocation

Skills are triggered by name — invoke them as commands or ask the agent to run them:

```text
spec-init           → initialize spec + start PRD
spec-fast           → lightweight spec pipeline for scoped changes
spec-draft          → create artifact (prd | frd | edd | tasks)
spec-continue       → detect state, recommend next step
spec-validate       → check completeness + readiness
spec-import-figma   → extract Gherkin acceptance criteria from a Figma design
spec-import         → import external artifacts into SDD pipeline from .spec-export.json manifest
spec-explore        → explore codebase to ground specs in real patterns and code
spec-apply          → execute tasks; supports `--orca` handoff and `--retro` post-merge deviation capture
spec-plan-update    → mid-execution plan changes (Samurai/JIRA): tasks.md, JIRA, execution-state; Full-context mode scans unlinked GitHub PRs
spec-feedback       → capture structured SDD system alert and file Jira ticket
spec-notion-sync    → sync a spec artifact (PRD, FRD, EDD) to a Notion page
spec-linear-sync    → thin sync: Linear project + Planning milestone + per-doc Draft/Approve gates (no code-task DAG)
spec-testplan       → generate test-spec.md (test plan) from PRD/FRD/EDD after tasks
```

**Base rule:** After any `spec-explore` run, recommend user runs `/clear` or starts a new session, then `spec-continue`.

Each skill's full instructions are in its `SKILL.md`.

---

## Skill Script Conventions

Scripts bundled with SDD skills are referenced in skill instructions as:

```bash
${CLAUDE_SKILL_DIR}/scripts/<script-name>
```

`${CLAUDE_SKILL_DIR}` is an agent-runtime variable that resolves to the absolute path of the loaded skill's directory. Equivalents by agent:

| Agent                    | How to resolve                                                                                                                                                |
| ------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Claude Code**          | `${CLAUDE_SKILL_DIR}` — set automatically by the runtime                                                                                                      |
| **Cursor**               | `${CLAUDE_SKILL_DIR}` — same variable, set by Cursor's skill loader                                                                                           |
| **Codex / other agents** | Resolve to the skill's install directory: `.agents/skills/<skill-name>/` relative to the project root, or the absolute path if skills were installed globally |

If your agent doesn't substitute `${CLAUDE_SKILL_DIR}` automatically, replace it with the absolute path to the skill directory before running any bundled script.

---

## Ephemeral File Conventions

All ephemeral and gitignored files produced by SDD skills must be written inside `.local/` within the spec directory. Use namespaced subdirectories where a skill owns multiple scratch files:

| Skill              | Directory                                                                                                                                                  |
| ------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `spec-explore`     | `.specs/{id}/.local/` (`EXPLORATION.md`) and `.specs/{id}/.local/explore/` (per-repo findings)                                                             |
| `spec-draft`       | `.specs/{id}/.local/draft/`                                                                                                                                |
| `spec-validate`    | `.specs/{id}/.local/validate/`                                                                                                                             |
| `spec-fast`        | `.specs/{id}/.local/fast/`                                                                                                                                 |
| `spec-plan-update` | `.specs/{id}/.local/spec-plan-update/` (proposal + intermediate JSON), `.specs/{id}/.local/spec-discover-work/` (Full-context prefilter + candidates JSON) |
| `spec-continue`    | `.specs/{id}/.local/` (`planning-gate.json` — artifact-1 planning-gate choice/resolution, Section C0)                                                      |

The `.specs/**/.local/` gitignore pattern is managed by `spec-init`. Never write non-committed output to the spec directory root.

---

## Plugin Version Management

When editing **plugin source** (skills, SKILL.md under `plugins/sdd/`), update `version` in `.claude-plugin/plugin.json`, `.cursor-plugin/plugin.json`, and `.codex-plugin/plugin.json`, and in the `sdd` entries of the root `.claude-plugin/marketplace.json` and `.cursor-plugin/marketplace.json`. CI gates merge — see `plugins/agent-plugins/skills/agent-plugin-maintenance/SKILL.md`.
