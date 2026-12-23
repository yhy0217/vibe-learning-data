# Rootly (rootly)

Plugin that wires the [Rootly hosted MCP server](https://docs.rootly.com/integrations/mcp-server) into your workspace. No bundled skills — install the plugin to get the MCP connection only.

## What it provides

- **MCP server:** `rootly` → `https://mcp.rootly.com/mcp-codemode`
- **Tools (via Rootly):** incident search and management, on-call schedules, related-incident analysis, handoff summaries, and 200+ API-backed tools exposed through Code Mode meta-tools (`list_tools`, `tool_search`, `get_schema`, `execute`).

Code Mode is Rootly's recommended hosted endpoint — it keeps token usage low by letting the model discover and chain tools server-side instead of loading the full tool surface on every turn.

## Installation

**Cursor:**

```text
/add-plugin rootly
```

**Claude Code:**

```text
/plugin marketplace add faire/shared-eng
# or: /plugin marketplace add git@github.com:Faire/shared-eng.git
/plugin install rootly@faire-shared-eng
/reload-plugins
```

**Faire CLI (any supported AI tool):**

```bash
faire mcp install cursor rootly
faire mcp install claude rootly
```

On first use, your editor opens a browser OAuth flow to log in to Rootly and grant access. Your Rootly permissions govern what the assistant can access.

## Authentication

OAuth2 is handled automatically by supported MCP clients (Cursor, Claude Code, Claude Desktop). No API token configuration is required.

For clients that do not support OAuth2, see [Rootly MCP authentication](https://docs.rootly.com/integrations/mcp-server#authentication) for API token setup.

## Plugin structure

```text
plugins/rootly/
├── .claude-plugin/
│   └── plugin.json   # Claude Code manifest
├── .cursor-plugin/
│   └── plugin.json   # Cursor manifest (inline mcpServers)
├── .mcp.json         # Claude Code MCP server config
└── README.md
```

## References

- [Rootly MCP documentation](https://docs.rootly.com/integrations/mcp-server)
- [MCP Servers at Faire](https://app.notion.com/p/3032efb5c25a801983edd95d19210715)
