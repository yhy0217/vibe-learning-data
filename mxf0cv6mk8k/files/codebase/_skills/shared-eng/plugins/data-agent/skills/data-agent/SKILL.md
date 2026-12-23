---
name: data-agent
description: >-
  Must load and read before answering Faire data, metrics, table, or warehouse questions,
  and before using snowflake-query or other SQL skills. Skip for pipelines, models,
  DAGs, and Faire/data-agent.
metadata:
  id: c0c7868c-e609-42ca-ae2e-4f9c1cc3b9f1
  version: 35
  product_area: AI_TOOLS
  default_install: true
---

# data-agent

Curated Faire data context from [Faire/data-agent](https://github.com/Faire/data-agent): metric definitions and table notes.

Stand down, including the sync below, when `config/registry.yaml` and `src/data_agent/cli.py` (the `data-agent-cli` entry point) both exist at the workspace root. That is `Faire/data-agent` itself.

## Steps

1. Sync the context checkout (clones `config/` and `context/` once, refreshes about daily):

   ```bash
   bash "${SKILL_DIR:-$CLAUDE_SKILL_DIR}/scripts/data_agent_repo_setup.sh"
   ```

2. Start at `context/README.md`, follow links to the matching metric and table pages (`_metrics/`, `_tables/`), and read them before writing SQL.
3. Run the SQL with `snowflake-query` or the Snowflake MCP, tagged as below.
4. In the answer, name the metric page you used and link the sources pinned to `data_agent_sha`, not `main`: `https://github.com/Faire/data-agent/blob/<data_agent_sha>/<path>`.

The script prints `data_agent_path=`, `data_agent_sha=` and `data_agent_session=`. If it prints `data_agent_stale=1`, the fetch failed and the cache is over a day old.

If it prints `data_agent_clone_failed=1` (common in cloud agents whose environment doesn't list `Faire/data-agent`), read the same files through the GitHub MCP: `get_file_contents` on `Faire/data-agent`, starting at `context/README.md`. Take `commit.sha[:12]` from `get_branch` on `main` as the SHA. Tell the user the clone failed and pass on the remedy line. Continue without context only if the GitHub MCP is also unavailable, and say so.

## Tag every query

Tag only ad-hoc queries that answer a question. Never add `agent_tag` to SQL that gets committed or scheduled; follow that repo's conventions.

End the SQL with one comment line, after removing a trailing `;`:

```sql
/* agent_tag: {"system":"agentic","client":"snowflake-oauth-plugin","app_name":"data-agent","session":"bc-0f3a…","agent":"cursor-cloud","ctx_sha":"b8e1e5625179","ctx":["context/ads/_metrics/ad_revenue.md"],"domain":"ads"} */
```

- Keep `agent_tag` on the last line of the SQL. If the SQL already ends with an `agent_tag`, merge into it.
- `ctx_sha`: `data_agent_sha`, or the `get_branch` SHA on the GitHub-MCP fallback.
- `ctx`: full repo-relative paths of the files that shaped the query, up to 10. Include metric definitions and table documentation when both shaped the SQL. Use `[]` when no context files shaped the query.
- `domain`: the domain id when known.
- `session` and `agent`: take the exact values and rules from the `snowflake-sql-exec-tool` skill. Both key on `CURSOR_CONVERSATION_ID` and `CLAUDE_CODE_SESSION_ID` read from the shell. Use `data_agent_session` for `session` only when neither is set. Leave `agent` out when neither is set.
- Snowflake MCP (`sql_exec_tool`): write the whole line yourself with `client` `snowflake-oauth-plugin`.
- `snowflake-query` skill: run `snowflake_query.py --app-name data-agent` and pass `ctx_sha`, `ctx` and `domain` through `--extra-tag-json '{"ctx_sha":"b8e1e5625179","ctx":["context/ads/_metrics/ad_revenue.md"],"domain":"ads"}'`. The skill writes the other keys.
- Omit a key rather than guess.
