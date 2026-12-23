---
name: ai-mode-dashboard
description: Create, inspect, and update Mode Analytics reports and HTML dashboards through the mode-dashboard plugin's CLI (mode_cli.py), and validate and preview the SQL against Snowflake with the datacli_snowflake MCP before pushing it to Mode. Use this skill whenever the user wants to build a new Mode dashboard, add or edit SQL queries in a Mode report, update a report's HTML layout, inspect an existing report's queries or runs, or preview a report. Trigger this skill even if the user just says "Mode report", "Mode dashboard", "create a report in Mode", "update the chart in Mode", or "write a Snowflake query for Mode".
metadata:
  product_area: DATA_TOOLS
  id: b6dd9d84-96ba-411b-98d6-201b45347d55
  version: 1
---

# Mode Dashboard Skill

Use this skill when working with Mode Analytics reports. It drives Mode through the `mode-dashboard` plugin's CLI, not the retired `datacli_mode` MCP, and adds Snowflake SQL validation plus conventions for writing HTML dashboards.

For anything beyond SQL and HTML layouts (native charts, calculated fields, notebooks, collections, backups and restores, query parameters), use the plugin's `mode-dashboard` skill directly.

## Prerequisites

- **Plugin installed.** Install `mode-dashboard` from [Faire/ai-workspace](https://github.com/Faire/ai-workspace/tree/main/plugins/mode-dashboard) with `/add-plugin mode-dashboard`. Find the plugin's `mode-dashboard` skill folder, which contains `scripts/mode_cli.py`; the commands below call it `${MODE_SKILL_DIR}`. If the plugin is not installed, stop and ask the user to install it. Do not fall back to the `datacli_mode` MCP.
- **Mode credentials.** The CLI reads them from the user's published credentials and tells you what is missing. If a command reports missing credentials or an expired session cookie, relay its message. Usually the user runs `source ./cli/main.sh && datacli aws auth datastaging && datacli mode auth` on their laptop from the datascience repo, then you retry. Never ask the user to paste a token or cookie into the chat. To check the setup, run `python3 ${MODE_SKILL_DIR}/scripts/mode_cli.py --check-setup`.
- **Editable report.** For any write operation, the report description in the Mode UI must contain `ai_editable:true`. Without it, all write tools refuse.
- A report token is the path segment after `/reports/` in the report's Mode URL.

## Running Mode tools

Every Mode operation is a `mode_cli.py` call with a JSON argument string:

```bash
python3 ${MODE_SKILL_DIR}/scripts/mode_cli.py get_report_details '{"report_token":"abc123"}'
python3 ${MODE_SKILL_DIR}/scripts/mode_cli.py --describe add_query_to_report,update_html_report
```

- Use `--describe tool1,tool2` to get exact parameters before the first call. Unknown or missing arguments are rejected with a structured error; fix them from that error instead of retrying blindly.
- Success prints JSON to stdout. Errors print `{"error": ..., "type": ...}` to stderr and exit non-zero.
- Snowflake uppercases column names, so use uppercase column names in JSON arguments (`ORDER_DATE`, not `order_date`).

Tools this skill uses:

| Tool                    | Purpose                                                                                            |
| ----------------------- | -------------------------------------------------------------------------------------------------- |
| `get_report_details`    | Report metadata: name, description, space, view URL, HTML preview, `ai_editable` status            |
| `get_report_queries`    | List the queries in a report (`include_sql` to include the SQL)                                    |
| `get_query`             | Full details of one query: SQL, run token, metadata                                                |
| `get_report_runs`       | List runs, or per-query state and errors for one `run_token`                                       |
| `get_report_run_pdf`    | Export a run as a PNG preview; returns `output_path`                                               |
| `add_query_to_report`   | Add a SQL query (`report_token`, `query`, `query_name`)                                            |
| `update_query`          | Replace a query's SQL (`report_token`, `query_token`, `query_sql`)                                 |
| `update_html_report`    | Replace the HTML layout (`html_content` or `html_file_path`)                                       |
| `run_report`            | Run all queries in a report, or one with `query_token` (single-query runs need the session cookie) |
| `get_query_run_results` | Fetch results of a run as JSON or CSV                                                              |
| `create_report`         | Create a blank report (needs the session cookie; `ai_editable:true` is added automatically)        |
| `clone_report`          | Clone a report including queries, charts, and layout (needs the session cookie)                    |

### datacli_snowflake MCP (Snowflake)

- `validate_query` — Check if a SQL query is syntactically valid without executing it. Use this to catch errors before adding or updating queries in a report.
- `query` — Execute a SQL query against Snowflake and return results. Use this to preview data, verify column names, or confirm a query returns the expected shape before wiring it into a dashboard.

All queries target the **Snowflake** data source for `indigofair` (hardcoded). The report view URL pattern is: `https://data.tools2.faire.team/mode/reports/<report_token>`.

## Recommended workflow

### Reading / inspecting an existing report

1. `get_report_details` — confirm the report exists and check editability
2. `get_report_queries` — see what queries are already there
3. `get_query` — inspect individual query SQL if needed
4. `get_report_runs` — find recent runs; grab a `run_token` for preview
5. `get_report_run_pdf` — render a visual snapshot (returns a PNG path)

### Creating or updating a dashboard

1. Get the **report token** from the user, or create a blank report with `create_report` (needs the session cookie) and use the token it returns.
2. `get_report_details` — verify `ai_editable` is true; if not, ask the user to add `ai_editable:true` to the report description in the Mode UI.
3. Design the SQL queries needed to power the dashboard.
4. **Validate and preview each query before adding it to the report:**
   - `validate_query` — catch syntax errors early
   - `query` (with a `LIMIT`) — preview the data to confirm column names, types, and shape are what you expect. This is especially important for getting column casing right in the HTML layout.
5. `add_query_to_report` for each validated query (returns a query token per query).
6. Build the HTML/JS layout string that references the query results.
7. `update_html_report` with the HTML layout. Fix any `warnings` it returns.
8. `run_report` to populate the data, then `get_report_runs` to confirm every query succeeded.
9. `get_report_details` to confirm the update landed, then `get_report_run_pdf` to preview it.
10. Share the `view_url` with the user.

### Updating queries in an existing report

1. `get_report_queries` — find the query to update
2. `get_report_details` — verify `ai_editable` is true for the report; if not, ask the user to add `ai_editable:true` to the report description in the Mode UI.
3. `get_query` — read the current SQL and confirm it contains `ai_editable:true`. If it doesn't, ask the user to add it in the Mode UI. Write tools need the marker on the query as well as the report.
4. **Validate the new SQL before pushing it:**
   - `validate_query` — confirm the new SQL is syntactically valid
   - `query` (with a `LIMIT`) — preview results to make sure the change behaves as expected
5. `update_query` with the validated SQL. If a write returns a `PermissionError`, stop and relay its fix steps to the user.
6. `run_report`, then optionally `get_report_runs` → `get_report_run_pdf` to preview the result

## Writing HTML layouts

Generate a single block of HTML/CSS/JavaScript. All CSS goes in `<style>` tags and all JS goes in `<script>` tags — Mode does not support separate files.

### Mandatory boilerplate

Always include the Mode header and the standard helpers:

```html
<div class="mode-header embed-hidden">
  <h1>{{ title }}</h1>
  <p>{{ description }}</p>
</div>

<script>
  // Case-insensitive column getter — Mode/Snowflake casing is unpredictable
  var getVal = function (row, key) {
    return row[key] || row[key.toUpperCase()] || row[key.toLowerCase()] || "";
  };

  // Safe JSON parser for VARIANT/JSON columns
  var safeJSON = function (str) {
    if (!str) return null;
    if (typeof str === "object") return str;
    try {
      return JSON.parse(str);
    } catch (e) {
      return null;
    }
  };

  // Polling init — datasets is NOT available on DOM load
  var init = function () {
    var dataset = datasets.filter(function (d) {
      return d.queryName === "QUERY_NAME";
    })[0];
    if (!dataset || !dataset.content) {
      setTimeout(init, 500);
      return;
    }
    renderDashboard(dataset.content);
  };

  init();
</script>
```

Replace `'QUERY_NAME'` with the actual query name in the report.

Headings and other copy that users should edit in Mode's presentation editor must be `<mode-text ... editable="true">` widgets rather than bare `<h1>`–`<h6>` or `<p>`. The `mode-dashboard` skill documents the exact pattern.

### ES5 compatibility — critical

Mode's script environment does **not** support ES2020+ syntax. This is a common source of silent failures.

| Avoid                            | Use instead                                               |
| -------------------------------- | --------------------------------------------------------- |
| `value ?? default`               | `value != null ? value : default` or `value \|\| default` |
| `obj?.prop`                      | `obj && obj.prop`                                         |
| `??=`                            | `if (x == null) x = default;`                             |
| Arrow functions in some contexts | `function(x) { return x; }` for safety                    |

For NaN-to-default, use `(x === x) ? x : default` instead of `Number(val) ?? 0`.

### Understand data shape before building HTML

Before writing the HTML layout, use `query` (datacli_snowflake) with a `LIMIT` to inspect a few rows of actual data. This is especially important for:

- JSON/VARIANT columns (e.g., message fields, feedback content) — don't guess the nested structure
- Column casing — use the actual case returned by Snowflake
- Extracting text from nested JSON (e.g., `parts[].text_part.text`) — parse based on real data, not assumptions

Display parsed, human-readable content — never dump raw JSON to the user.

### External libraries

Prefer vanilla JS/CSS for layout and DOM manipulation. For charts and rich rendering, you can use CDN-hosted libraries like D3.js, Chart.js, or Marked.js (for markdown rendering). Ensure any library works in the ES5-compatible environment.

## Safety guidelines

- Always call `get_report_details` before writing to confirm `ai_editable`.
- Read existing queries before overwriting to avoid losing work.
- `update_html_report` replaces the entire layout — re-send the full HTML content, not just the changed portion. Read the current layout with `get_report_details` and merge your changes first.
- If a write returns a `PermissionError` because `ai_editable:true` is missing, do not attempt workarounds. Ask the user to add it in the Mode UI.
- Never call the Mode API directly (`curl`, `requests`, and similar) or edit `mode_cli.py` to get around the `ai_editable` gate.
- Before changing an existing report, back it up with the `mode-dashboard` skill's `backup_report` tool.
