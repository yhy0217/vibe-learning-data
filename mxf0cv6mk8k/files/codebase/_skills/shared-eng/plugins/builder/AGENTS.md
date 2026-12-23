# Builder — Agent Context

See [README.md](./README.md) for plugin documentation.

## Invocation

User entrypoints:

```text
idea         → route and file an Idea issue; never create a project
groom-ideas  → walk Ideas; Accept creates a Backlog project (tier/type/DRI then)
```

Internal references retained because those entrypoints use them:

```text
amplified-os · linear-mcp · snowflake-mcp · ask-user-question
```

Linear is the only durable store. Do not create `.specs/` or other local project artifacts.

When editing plugin source, keep the versions in `.claude-plugin/plugin.json`,
`.cursor-plugin/plugin.json`, and `.codex-plugin/plugin.json` synchronized and update the
Claude/Cursor marketplace entries.
