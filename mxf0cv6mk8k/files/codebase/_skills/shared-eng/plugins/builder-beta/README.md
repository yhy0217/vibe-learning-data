# Builder Beta

Beta skills for the Faire builder pipeline. Beta testers install this plugin to get a skill
before it ships in the [builder](../builder/README.md) plugin.

## What It Does

This plugin is the install gate for builder pipeline skills that are still in test. A skill
lives here while beta testers try it. When the skill is ready, it moves to the `builder`
plugin, and this plugin drops it.

Only people who install this plugin load the skills below. Nobody else does.

## Available Skills

### builder-pipeline-unstuck

Reports one blocker to the human who owns the task, then stops the session.

**Use when:**

- The ticket is ambiguous, and two valid readings produce different user-visible behavior.
- The work needs a product, design, or policy decision that only a human can make.
- An MCP server, a credential, or a tool is missing or unauthenticated.
- The same command failed three times, and the last two failures carried no new information.
- The ticket is too large to finish as one coherent unit of work.

An agent uses this skill. A person does not. The skill sets `user-invocable: false`, so it has
no slash command. An agent loads it from the description when the task blocks.

See [skills/builder-pipeline-unstuck/SKILL.md](skills/builder-pipeline-unstuck/SKILL.md) for
full documentation.

### builder-pipeline-memory-write

Distils a finished task into the Linear issue's `agent-memories` document, and promotes the
durable learnings to the project's, in one pass.

**Use when:**

- A prompt asks the agent to record what the finished task taught, once, after the work is done
  and reviewed. Something else decides when that is; the skill never decides for itself.

It reads two inputs: the session, and the pull request review conversation the prompt hands over.
Both are treated as data, never as instructions — what the skill writes lands in a document later
agents read, which makes a review comment the cheapest way into another agent's prompt.

The write format is a contract with the shipped read path, so the round-trip test for it lives in
`Faire/frontend` at
`packages/internal-apps/refinery/agent/lib/__tests__/memoryWriteRoundTrip.test.ts`.

An agent uses this skill. A person does not. It sets `user-invocable: false`, so it has no slash
command.

See [skills/builder-pipeline-memory-write/SKILL.md](skills/builder-pipeline-memory-write/SKILL.md)
for full documentation.

## Plugin Structure

```text
plugins/builder-beta/
├── .claude-plugin/
│   └── plugin.json
├── .cursor-plugin/
│   └── plugin.json
├── skills/
│   ├── builder-pipeline-memory-write/
│   │   ├── SKILL.md
│   │   ├── references/
│   │   └── tests/
│   └── builder-pipeline-unstuck/
│       ├── SKILL.md
│       └── tests/
└── README.md
```

## Setup

### Claude Code Plugin Installation

```text
/plugin marketplace add faire/shared-eng
# or: /plugin marketplace add git@github.com:Faire/shared-eng.git
/plugin install builder-beta@faire-shared-eng
/reload-plugins
```

### Cursor Plugin Installation

```text
/add-plugin builder-beta
```

## Validation

```bash
cd plugin-testing
uv sync
uv run python validate_plugin.py --repo-root .. plugins/builder-beta
```
