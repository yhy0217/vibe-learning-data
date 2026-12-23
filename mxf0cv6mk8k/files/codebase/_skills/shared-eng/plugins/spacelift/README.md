# Spacelift (spacelift)

Plugin that wires the [Spacelift remote MCP server](https://docs.spacelift.io/integrations/api-development-with-mcp.html) into your workspace. No bundled skills — install the plugin to get the MCP connection only.

## What it provides

- **MCP server:** `spacelift` → `https://faire.app.spacelift.io/mcp`
- **Tools (via Spacelift):** `discover`, `query`, and read-only `provider` when you grant **`mcp:read`** at OAuth consent. Decline **`mcp:write`** unless you intentionally need mutations or Intent lifecycle tools.

## Installation

**Cursor:**

```text
/add-plugin spacelift
```

**Claude Code:**

```text
/plugin marketplace add faire/shared-eng
# or: /plugin marketplace add git@github.com:Faire/shared-eng.git
/plugin install spacelift@faire-shared-eng
/reload-plugins
```

On first use, your editor opens a browser OAuth flow against your Spacelift account. Your Spacelift RBAC and login policies govern what the assistant can access.

## Authentication scopes

| Scope       | Access                                                                                       |
| ----------- | -------------------------------------------------------------------------------------------- |
| `mcp:read`  | `discover`, `query`, read-only `provider` (recommended default)                              |
| `mcp:write` | `mutate`, Allows use of Spacelift Intent, which we do not use at Faire (recommended uncheck) |

See [Spacelift MCP scopes](https://docs.spacelift.io/integrations/api-development-with-mcp.html#scopes).

## Plugin structure

```text
plugins/spacelift/
├── .claude-plugin/
│   └── plugin.json   # Claude Code manifest
├── .cursor-plugin/
│   └── plugin.json   # Cursor manifest (inline mcpServers)
├── .mcp.json         # Claude Code MCP server config
└── README.md
```

## References

- [Spacelift MCP documentation](https://docs.spacelift.io/integrations/api-development-with-mcp.html)
- [Spacelift remote MCP changelog](https://feedback.spacelift.io/en/changelog/announcing-the-spacelift-remote-mcp-server)
