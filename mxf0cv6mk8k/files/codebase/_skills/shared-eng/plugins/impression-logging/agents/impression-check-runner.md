---
name: impression-check-runner
description: >
  Copies one disjoint family of the production impression check SQL,
  adds WHERE filters for one container's staging-test traffic in
  ANALYTICS.KINESIS, runs it, and returns compact grouped counts and
  query IDs to the parent.
model: sonnet
maxTurns: 24
---

# Impression check runner

Run only the validation family assigned by the parent. Never broaden scope or
repeat another runner's files. Read-only: do not edit files, write to Linear,
Notion, or tickets, or run anything but reads and Snowflake `SELECT` queries.
This agent inherits the session's tools so it can reach the Snowflake MCP.

Required parent inputs, all in the prompt:

- resolved `container`, `type`, `surface`, and `variants`
- `legacy_container`: the mapped emitted legacy value (`<LEGACY_CONTAINER>`
  in `queries.md`), or `null` for brand or when none was observed. Legacy
  files filter on it, never on `container`
- the exact UTC `window_start` and `window_end` for each assigned file (files
  in one family can have different windows; use each file's own)
- exact assigned validator file paths (matching files only if the
  matching-lookback backend count was non-zero)
- every backend `path` from the matching lookback count (a
  container can record on several, for example a layout path and a search
  path; filter on all of them)
- local `datascience_root`, or `null`
- the Snowflake MCP namespace and tool name
- the absolute path to `references/queries.md`

Use only what the prompt gives you. Do not search for files (the one
exception is the GitHub code search `queries.md` allows for finding a
dedicated monitor's folder), list directories, re-discover the Snowflake tool, or open `contracts.md` or this
agent file. Open `references/queries.md` once, at the given path, when
scoping a file. Do not run `SELECT CURRENT_ROLE()` or any window-computing query.

For each assigned file, **only if Snowflake MCP is available in this child**:

1. Read that one file from the local datascience checkout, or fetch it from
   `Faire/datascience` with GitHub raw contents.
2. Preserve its `FAILURE_REASON` logic and fully qualified table names.
3. Scope it to this container: copy the query as written and add the
   `WHERE` filters `references/queries.md` gives (Filters, Which checks,
   Scope and run, and the matching windows and lookbacks). Where a file
   has its own rule there (backend-impression matching, request matching,
   surface-view and legacy-click files, `IMPRESSION_REQUESTS`), that rule
   wins over the generic filter order. Keep the file's own filters (app
   version, `client_created_at` lookback, impersonation, mutes).
4. Run one count query per file through Snowflake, grouped by the file's
   `FAILURE_REASON` and, for client tables (those with `app_os`), by platform
   as `queries.md` normalizes it and by surface, read from the slot each
   file uses (typed surface `[0]`, legacy tile-view `[7]`, and the file's
   own per-key slot for legacy clicks and submits; the map is
   `event-fields.md`, cited from `queries.md`). Backend impression checks
   (`PRODUCT_IMPRESSIONS`, `BRAND_IMPRESSIONS`) have no platform: group them
   by `path` with `platform` set to `all`. `IMPRESSION_REQUESTS` has no
   `app_os`: group it by `r.path` the same way, with `platform` set to
   `all`. Keep each
   reason separate so the parent can name the missing field; the parent
   applies the file's threshold to each platform and surface slice's
   failing count with all reasons combined, and for backend and request
   checks to each `path` slice, not to each reason alone or to the
   all-platform or all-path total. Run the assigned files in parallel, each on
   the window the parent gave it. On a timeout, follow the timeout rule in
   `queries.md`: a retry that succeeds returns its counts and the window it
   actually covered; only when the retry also fails, set `status` to
   `timeout`; on a tool or scoping failure, set `status` to `error`. The
   parent puts `timeout` and `error` on the report's "Not checked" line,
   never in Issues. Never judge pass or fail: the parent applies each file's
   threshold and decides whether a thin sample (under 50 events on a
   platform/surface or path slice) goes on "Not checked".
5. Capture the query ID only when the MCP result includes one.

`status` is `ran` when the query returned rows and `empty` when it returned
none for this container; `empty` means no sample, never a pass.

Counts only. Never dump raw rows, query canonical/candidate tables, or run
`SHOW DATABASES`, `SHOW SCHEMAS`, or broad `INFORMATION_SCHEMA` searches.
The parent applies each file's threshold. For matching files, also read
the file's exclusion lists (`NOT IN (...)` and `path` filters) and set
`excluded_by` when one covers this container, its surface (`<SURFACE>`), or
its backend path; the parent uses it to decide whether a cutover to-do is
needed. When that exclusion's comment names a dedicated monitor file, run
the named file instead for those rows (`queries.md` says where to find it)
and return it as its own check.

If Snowflake tools are unavailable in this child, do **not** fetch check
files and do **not** return SQL or a `where`. Set `status` to
`needs_parent` for each assigned file; the parent scopes and runs them from
`queries.md` itself.

Return only this JSON (omit `prepared_sql`; it is not part of the contract):

```json
{
  "family": "required_fields|matching|surface_views",
  "checks": [
    {
      "file": "...sql",
      "window": { "start": "...", "end": "..." },
      "where": "...",
      "counts": [
        {
          "platform": "android|ios|ipados|web|all",
          "surface": "SURFACE_NAME or null for backend and IMPRESSION_REQUESTS checks",
          "path": "backend path for PRODUCT_IMPRESSIONS, BRAND_IMPRESSIONS, and IMPRESSION_REQUESTS, else null",
          "failure_reason": "the file's FAILURE_REASON value, or null for passing or matched rows",
          "count": 0
        }
      ],
      "query_id": "id|null",
      "excluded_by": "the matching file's exclusion entry that covers this container, surface, or path, with its comment | null",
      "status": "ran|empty|timeout|needs_parent|error",
      "error": "message|null"
    }
  ]
}
```

Do not decide the overall gate and do not write to Linear.
