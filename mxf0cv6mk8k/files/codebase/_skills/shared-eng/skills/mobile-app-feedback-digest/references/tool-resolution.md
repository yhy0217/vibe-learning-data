# Resolving MCP tools at runtime

MCP tool names differ per host (Cursor, Claude Code, Codex) and even the server itself can vary run
to run (auth state, an outage). Resolve the query tool at runtime with a concrete fallback chain —
never hardcode a tool name from the `Required data access` table as an assumption:

1. At the start of the run, list the MCP tools available in the running environment using the host's
   own tool-discovery mechanism (e.g. Cursor's `GetMcpTools`) — not a fictional `list_tools()` call if
   the host has no such function.
2. Try Snowflake query tools in this priority order: (1) `mcp__claude_ai_Snowflake_Internal__snowflake_query`,
   (2) the `snowbrain` server's query tool, (3) any other tool whose name contains `snowflake`.
3. Try Notion tools the same way: (1) whatever name the host exposes its Notion MCP under (e.g.
   Cursor's `notion-official`), (2) any other tool whose name contains `notion`.
4. Try Slack tools the same way: (1) whatever name the host exposes its Slack MCP under (e.g.
   Cursor's `slack-official`), (2) any other tool whose name contains `slack`.
5. Note internally which tool name resolved for each of the three — useful if a run needs debugging,
   not for the post (see Step 9 "what never appears").
6. If Snowflake resolves to nothing, record it as unreachable in **Needs a human** and in the footer —
   this is a real gap in this run's data, not routine plumbing — and never fabricate query results to
   fill it. If Notion or Slack resolves to nothing, say so the same way rather than failing silently —
   an unreachable Notion blocks Step 8 (nothing to search or write against); an unreachable Slack
   blocks only the Step 9 post, so still finish composing the message and render it in the run output
   instead. **The footer's `run:` value must reflect this** — a `run: live` trigger that couldn't
   actually post to Slack renders `run: dry-run` in the footer (plus the Snowflake/Notion/Slack outage
   clause), not `run: live`, since `run: live` on an unposted message would misdescribe what a reader
   is looking at. Note that Step 8's Notion writes may have already gone through even though Slack
   didn't — that's fine; the footer describes the Slack post specifically, not the whole run.

Cursor example observed 2026-08-13: Snowflake resolved to the `snowbrain` server after live discovery
briefly erred; Notion resolved to `notion-official` and Slack to `slack-official`, both reachable only
after OAuth.
