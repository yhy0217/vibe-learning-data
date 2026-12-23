# shared-eng

Shared engineering resources at Faire.

## Contents

| Directory            | Description                                                         |
| -------------------- | ------------------------------------------------------------------- |
| `skills/`            | [Agent Skills](https://agentskills.io) — actionable guides for AI   |
| `agents/cursor/`     | Shared subagents for Cursor                                         |
| `agents/claude/`     | Shared subagents for Claude Code                                    |
| `faire-agents/`      | Shared [Faire Agent](https://github.com/Faire/ai-executor) profiles |
| `docs/`              | Reference documentation                                             |
| `plugins/`           | Claude Code / Cursor plugins (SDD, PR Review, Self-Reflect)         |
| `skill-testing/`     | Skill verification framework                                        |
| `ai-configurations/` | Managed configuration files for AI tools (Cursor, Claude)           |

## Skills, Subagents, and Faire Agents

**Most of the time, you only need a skill.** Skills teach the AI how to perform specific tasks — launching an experiment, cleaning up a feature flag, writing unit tests. They're portable across tools, simple to write, and cover the vast majority of use cases. Each repo also has an `AGENTS.md` that configures baseline AI behavior — it's already set up and rarely needs to change. Use subagents when you need context isolation or parallel execution — they load skills to know how to do their work. Use Faire agents when you need a repeatable server-side workflow.

|                                | Skills                                                                                                                 | Subagents                                                                                                        | Faire Agents                                                                                          |
| ------------------------------ | ---------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------- |
| **What it is**                 | A document that teaches the AI _how_ to do a specific task — step-by-step workflows, review standards, domain patterns | A specialized AI assistant that runs in its own context window inside your IDE (Cursor, Claude Code, Firebender) | A multi-step automated workflow that runs server-side via `faire agent run`                           |
| **When to write one**          | You have task-specific knowledge that should be consistent across agents and conversations                             | You need to delegate a task from an IDE chat and get a result back                                               | You have a repeatable workflow that should run the same way every time, regardless of who triggers it |
| **Analogy (building a house)** | The instruction manuals — step-by-step guides for specific jobs that any worker can pick up and follow                 | A plumber or electrician — hired to do one focused job                                                           | The general contractor — sequences all the trades to build the house                                  |
| **Portability**                | Industry standard — works across all AI tools                                                                          | Tool-specific — similar concept across Cursor, Claude Code, and Firebender, but separate file per tool           | Faire-specific                                                                                        |

```mermaid
graph TD
    FA[Chat Agent or Faire Agent] --> S1[Subagent]
    FA --> S2[Subagent]
    FA --> S3[Subagent]
    S1 --> SK1[Skill]
    S1 --> SK2[Skill]
    S2 --> SK2
    S2 --> SK3[Skill]
    S2 --> SK4[Skill]
    S3 --> SK4
    S3 --> SK5[Skill]
    S3 --> SK6[Skill]
```

## Plugin Installation (Claude Code)

This repo is a Claude Code plugin marketplace. Add it once. `/plugin marketplace add` works with password/token-based auth (HTTPS) and SSH-based auth — use whichever matches your Git setup:

```text
/plugin marketplace add faire/shared-eng
# or: /plugin marketplace add git@github.com:Faire/shared-eng.git
```

### Spec-Driven Development (SDD)

```text
/plugin install sdd@faire-shared-eng
/reload-plugins
```

Then use SDD skills:

```text
/sdd:spec-init "My feature description"
/sdd:spec-continue
/sdd:spec-draft prd
```

See the [SDD README](plugins/sdd/README.md) for the full workflow and available skills.

> **Alternative (symlink-based install):** Run `faire ai tools sdd install` from inside your project repo to symlink skills into `.agents/skills/` with shorter command names (`/spec-init`, `/spec-draft`, etc.).

### PR Review

```text
/plugin install pr-review@faire-shared-eng
```

Then start reviewing PRs:

```text
/pr-review:review-prs
```

Fetches your GitHub review queue and walks through each PR with context-aware review guidance.

### Self-Reflect

```text
/plugin install self-reflect@faire-shared-eng
```

Then extract learnings from a session and apply them:

```text
/self-reflect:session-reflect
```

Extracts actionable learnings from session transcripts and drafts skill updates. Use the `self-improve` subagent to apply the changes.

## Plugin Installation (Cursor)

### SDD in Cursor

In a new Agent chat, run:

```text
/add-plugin sdd
```

Marketplace link: [SDD plugin for Cursor](https://cursor.com/marketplace?pluginId=1992)

Then use SDD skills in Cursor chat:

```text
/sdd:spec-init "My feature description"
/sdd:spec-continue
/sdd:spec-draft prd
```

See the [SDD README](plugins/sdd/README.md) for the full workflow and available skills.

### PR Review in Cursor

```text
/add-plugin pr-review@faire-shared-eng
```

Then start reviewing PRs:

```text
/pr-review:review-prs
```

Fetches your GitHub review queue and walks through each PR with context-aware review guidance.

### Self-Reflect in Cursor

```text
/add-plugin self-reflect
```

Then extract learnings from a session and apply them:

```text
/self-reflect:session-reflect
```

Extracts actionable learnings from session transcripts and drafts skill updates. Use the `self-improve` subagent to apply the changes.

For local plugin development and testing from this repo, see
[`docs/plugins-local-testing.md`](docs/plugins-local-testing.md).

## Guides

- [Skills Guide](docs/skills-guide.md) — How to organize and consume skills
- [Subagents Guide](docs/subagents-guide.md) — How to create and use subagents across Cursor, Claude Code, and Firebender
- [Creating Agents](skills/ai-create-agent/SKILL.md) — How to create Faire Agent profiles
