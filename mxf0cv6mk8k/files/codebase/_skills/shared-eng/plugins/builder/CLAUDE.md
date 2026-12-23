# Builder — Claude Code Context

See [README.md](./README.md) for plugin documentation.

User commands:

```text
/idea         → route and file an Idea issue; never create a project
/groom-ideas  → walk Ideas; Accept creates a Backlog project (tier/type/DRI then)
```

The `amplified-os`, `linear-mcp`, `snowflake-mcp`, and `ask-user-question` skills are internal
references used by those commands. Linear is the only durable store; do not create local spec
artifacts.

Keep all plugin manifest and marketplace versions synchronized when plugin source changes.
