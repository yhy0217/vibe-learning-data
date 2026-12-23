---
name: snowflake-sql-exec-tool
description: >-
  Use before every call to sql_exec_tool on the Snowflake MCP, under any server name.
  Not for SQL you only write, review or explain.
metadata:
  product_area: AI_TOOLS
  default_install: true
  id: 2da59db1-a28d-4f50-ab68-05191e50c3db
  version: 12
---

# Snowflake `sql_exec_tool`

For a question about Faire business data, load the `data-agent` skill first for metric definitions and table notes, then run its SQL here.

`sql_exec_tool` runs read-only SQL on Faire's Snowflake through the Portkey-hosted Snowflake MCP, which ships by default in Cursor and Claude Code. Queries run as the signed-in user, with their default role and secondary roles.

The server's name depends on how it was installed: `snowflake-oauth`, `Snowflake`, `faire-snowflake` or `snowflake`. The tool ID follows it, for example `mcp__snowflake-oauth__sql_exec_tool` in Claude Code, or `sql_exec_tool` on the `Snowflake` server in Cursor.

## When this applies

Load this skill the first time in a session that you are about to run SQL with `sql_exec_tool`, including when the user only asks to count, sample or check data, and follow it on every later call. It does not apply to SQL you only write, review or explain without running it, such as dbt models, `.sql` files, Airflow DAGs or queries for other databases, or to other Snowflake clients such as snowsql or Python connectors.

## Rules for every call

Apply these to every `sql_exec_tool` call in the session, including the lookup and `RESULT_SCAN` queries under [After a timeout](#after-a-timeout). If these rules are no longer in your context, for example after the conversation was summarized, load this skill again before the next call.

1. **Send one statement per call.** Use CTEs instead of temp tables or `SET`, because nothing carries over between calls.
2. **Name tables in full:** `ANALYTICS.<schema>.<table>`. Sessions have no current database, so `<schema>.<table>` fails with "You must specify the database".
3. **End the SQL with the `agent_tag` comment** from [Tag every query](#tag-every-query).
4. **After `Request timed out`, do not resend the query.** Follow [After a timeout](#after-a-timeout).

Keep queries short. Clients stop waiting after 1 to 5 minutes, depending on the client, and Snowflake cancels any query at 300 seconds.

If the tool is missing or needs authentication, ask the user to authenticate the Snowflake MCP: `/mcp` in Claude Code, or the MCP settings in Cursor.

## Tag every query

You can't set `QUERY_TAG` through the MCP (Snowflake fills it with `cortex-agent-<request id>` on its own), so mark each query with one trailing `agent_tag` comment on its own last line:

```sql
select count(*) as ads_brand_orders
from analytics.ads.brand_orders
where order_created_at >= '2026-11-03'
  and order_created_at < '2026-11-10'
/* agent_tag: {"system":"agentic","client":"snowflake-oauth-plugin"} */
```

- Use `system` `agentic` and `client` `snowflake-oauth-plugin`, exactly as written, as compact JSON. Reporting matches these values, so keep them even when the server or plugin has a different name.
- Add `"app_name":"<name>"` only when an application is behind the query. Use `"app_name":"data-agent"` when the session used information from the `data-agent` repo or the data agent (its context, skills or documents) to compose the query. When a person is chatting with Cursor or Claude directly and no application is involved, leave it out.
- Add `session` and `agent` when your shell can read them, so reporting can join the query to the conversation that ran it. Once per session, run `echo "cursor=$CURSOR_CONVERSATION_ID claude=$CLAUDE_CODE_SESSION_ID"` and reuse the result on every later call. If `cursor` is set, use `"session":"<cursor id>"` with `"agent":"cursor-cloud"` when the id starts with `bc-`, else `"agent":"cursor-local"`. Otherwise, if `claude` is set, use `"session":"<claude id>"` and `"agent":"claude-code"`. If you have no shell or both are empty, leave both fields out. Never invent or guess a value.
- When you run a query for Data Agent (`"app_name":"data-agent"`), also add `ctx_sha`, `ctx` and `domain` inside the same `agent_tag` JSON, using the values the `data-agent` skill gives you: `ctx_sha` is the context commit, `ctx` lists up to 10 context paths you used (`[]` if none applied), and `domain` is the data domain. Leave all three out when you have no values for them, and never invent or guess them. For example:

  ```sql
  /* agent_tag: {"system":"agentic","client":"snowflake-oauth-plugin","app_name":"data-agent","session":"bc-1a2b3c","agent":"cursor-cloud","ctx_sha":"b8e1e5625179","ctx":["context/ads/_metrics/ad_revenue.md"],"domain":"ads"} */
  ```

- Remove a trailing `;` before appending the tag. Otherwise `SELECT 1;` followed by a comment becomes a comment-only statement.
- If the SQL already ends in an `agent_tag` comment, merge into it: keep its keys, set `system` and `client`, and add `app_name`, `session`, `agent`, `ctx_sha`, `ctx` and `domain` if you have them. Never write a second comment.

## After a timeout

`Request timed out` means the client stopped waiting, not that Snowflake stopped. The query is usually still running, and Snowflake cancels it at its 300-second server-side timeout. Connection errors such as `fetch failed` can also hide a query that ran, so for a slow query, check with the lookup in step 2 before resending it.

1. **Do not resend it.** A retry starts a second copy that times out the same way.
2. **Find it.** Look up your recent MCP queries and pick the row whose `q` matches the SQL you sent:

   ```sql
   select query_id, execution_status, error_code, start_time,
          datediff('second', start_time, iff(end_time < start_time, current_timestamp(), end_time)) as elapsed_s,
          left(query_text, 200) as q
   from table(analytics.information_schema.query_history_by_user(result_limit => 1000))
   where query_tag like 'cortex-agent-%'
     and start_time >= dateadd(minute, -15, current_timestamp())
     and query_text not ilike 'list snow://%'
     and query_text not ilike '%query_history_by_user%'
   order by start_time desc
   ```

3. **Wait while it is `RUNNING`, and keep checking until it succeeds or fails.** Check about every 30 seconds, waiting with your own sleep or wait mechanism, not `SYSTEM$WAIT`, which holds a warehouse slot. If you have no way to wait, run the check again; each one takes about a second. Do not end your turn while the query is still running unless the user asks you to stop. Snowflake ends it within 300 seconds either way.
4. **On `SUCCESS`, read its result** instead of rerunning it. Results stay readable for 24 hours from any later call:

   ```sql
   select * from table(result_scan('<query_id>')) limit 1000
   ```

   Keep a `LIMIT`; responses over 250 KB are truncated.

5. **If it failed with error code 630** ("reached its statement or warehouse timeout"), do not rerun it as written. Narrow it with a date or partition filter, an aggregate or a `LIMIT`. For heavy scans or exports, use the `snowflake-query` skill if you have it; it has no client timeout.
6. **If you abandon it** (the user changed direction, or you are replacing it with a narrower query), cancel it first:

   ```sql
   select system$cancel_query('<query_id>')
   ```
