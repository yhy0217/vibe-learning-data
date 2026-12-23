# Builder

Two entrypoints used before Amplified work begins:

- `/idea` — capture a customer problem, route it, file a Linear Idea. Never creates a project.
- `/groom-ideas` — walk a team's Idea backlog; on Accept, create a Backlog Amplified project
  (tier, type, and DRI confirmed then).

Linear is the system of record. No local spec artifacts.

## Supporting references

Internal only (not user commands): `amplified-os`, `linear-mcp`, `snowflake-mcp`,
`ask-user-question`.

## Usage

```text
/idea "Retailers can't tell which brands ship fast"
/groom-ideas
/groom-ideas --team RETAILER
/groom-ideas https://linear.app/faire/issue/RET-123/...
```

Without `--team`, `/groom-ideas` recommends Linear teams matching the user's Workday pod
assignments (or offers nothing), then asks them to confirm or name the team.

Flow: `/idea` files → `/groom-ideas` decides → Accept creates the project.

## Installation

Cursor:

```text
/add-plugin builder
```

Claude Code:

```text
/plugin marketplace add faire/shared-eng
/plugin install builder@faire-shared-eng
/reload-plugins
```

Also ships a repo-scoped Codex manifest at `.codex-plugin/plugin.json`.

## Validation

```bash
cd plugin-testing
uv run python validate_plugin.py --repo-root .. plugins/builder

cd plugins/builder
tests/run-deterministic.sh
```
