# Subagents Guide

Subagents are specialized AI assistants that a parent agent can delegate tasks to. Each subagent runs in its own context window with a custom system prompt, specific tool access, and its own model. The parent agent hands off a task, the subagent works autonomously, and returns a result.

For how skills and subagents relate, see [Skills vs. Subagents](../README.md#skills-vs-subagents) in the README.

## When to Use Subagents

Most of the time, a [skill](skills-guide.md) is the right choice. Skills are simpler to write, work the same way across all tools (Cursor, Claude Code, Firebender), and don't need a separate context window. Reach for a subagent only when you need something a skill can't provide:

- **Context isolation.** Test runs, log analysis, and full-codebase search produce verbose output that bloats your main context. A subagent keeps that output in a separate window.
- **Parallel execution.** Multiple independent tasks can run simultaneously in their own contexts.
- **Tool restriction.** You can limit a subagent's tools so it stays focused — for example, a reviewer that can't write files, or a researcher that can't run commands.

**When not to use them:** If a task can be handled in the current context — e.g., by having the agent load a skill directly — there's no need to spin up a subagent. Each subagent also has startup overhead and its own token usage, so they aren't free.

## Writing Good Subagents

Domain knowledge — coding conventions, review standards, team patterns — should live in skill files, not in subagent prompts. A subagent should be a thin wrapper that loads the skills it needs and defines the workflow steps and output format. This keeps the subagent focused and means there's one place to update a convention rather than updating every subagent that uses it.

- **Prompts should be lean.** The subagent's prompt body should only contain workflow steps and output format. Everything else should be in a skill file that the subagent loads at startup.
- **Descriptions matter.** The `description` field is the routing signal the AI uses to decide when to delegate. A specific description like _"Use when implementing OAuth flows"_ works much better than a vague one like _"Use for code tasks."_

## How Subagents Use Skills

Subagents have their own context window and do **not** automatically inherit skills from the parent conversation. Frontmatter is parsed by the tool's infrastructure to configure the subagent (model, permissions, etc.) — the LLM only sees the markdown body as its system prompt. This means a frontmatter field like `skills` only works if the tool's infrastructure knows how to process it:

### Claude Code — `skills` frontmatter field

In Claude Code, you can list skills in the `skills` frontmatter field. The full skill content is injected into the subagent's context at startup. See [Claude Code docs on preloading skills](https://code.claude.com/docs/en/sub-agents#preload-skills-into-subagents).

### Cursor and Firebender — explicit `Read` instructions

Neither Cursor nor Firebender currently has a native skills injection mechanism. Until they support a `skills` frontmatter field like Claude Code, the workaround is to make skill loading the first explicit step in the subagent's prompt. The subagent will likely follow these instructions, but there's no platform-level guarantee it will read the files before proceeding:

```markdown
Your first action must be to read these skill files:

- `.cursor/skills/kotlin/SKILL.md`
- `.cursor/skills/ai/code-review/SKILL.md`

Apply everything in those files before proceeding.
```

## Comparing Claude Code, Cursor, and Firebender Subagents

All three use the same basic structure: a markdown file with YAML frontmatter, where the `description` field drives automatic delegation and the body becomes the system prompt. The differences in frontmatter fields, scan directories, and model aliases mean you need a separate file per tool — but since subagents should be lean wrappers around shared skills, this is quick to do. Only write subagents for the tools your repo actually uses (e.g., if frontend only uses Cursor, only write Cursor subagents).

Key differences:

- **Scan directories**: Claude Code reads `.claude/agents/`. Cursor reads `.cursor/agents/` (with `.claude/agents/` and `.codex/agents/` as compatibility fallbacks; `.cursor/` takes precedence). Firebender reads paths listed in `firebender.json`.
- **Skills injection**: Claude Code has a `skills:` frontmatter field. Cursor and Firebender require explicit `Read` instructions in the prompt body (see [above](#cursor-and-firebender--explicit-read-instructions)).
- **Model aliases**: Claude Code uses `sonnet`/`opus`/`haiku`/`inherit`. Cursor uses `fast`/`inherit`/specific model ID. Firebender uses `small`/`medium`/`large`/`inherit`.
- **Delegation**: Claude Code and Cursor make all subagents callable automatically. Firebender requires `callable: true`.

For other frontmatter fields (permissions, hooks, memory, background execution, etc.), see the official docs in [Further Reading](#further-reading).

## Where Subagents Should Live

Since each tool has its own frontmatter fields, subagent files are organized by tool. Files that apply to multiple repos live in shared-eng; repo-specific subagents live in the repo itself.

> **Note on naming:** Cursor and Claude Code call these "subagents" but store them in a directory called `agents/`.

| Scope          | Claude Code                 | Cursor                      | Firebender                                |
| -------------- | --------------------------- | --------------------------- | ----------------------------------------- |
| Multiple repos | `shared-eng/agents/claude/` | `shared-eng/agents/cursor/` | `shared-eng/agents/firebender/`           |
| One repo only  | `.claude/agents/`           | `.cursor/agents/`           | Listed in `firebender.json`               |
| Personal       | `~/.claude/agents/`         | `~/.cursor/agents/`         | Listed in `~/.firebender/firebender.json` |

For shared subagents, symlink the relevant tool folder into each repo:

```bash
ln -s ../../shared-eng/agents/cursor .cursor/agents
```

You only need to write subagents for the tools your repo actually uses. Project subagents should be checked into version control so your whole team benefits.

## Further Reading

- [Cursor Subagents](https://cursor.com/docs/context/subagents)
- [Claude Code Subagents](https://code.claude.com/docs/en/sub-agents)
- [Firebender Agents](https://docs.firebender.com/api-reference/agents)
- [Skills Guide](skills-guide.md) — how to write and organize the skills your subagents load
