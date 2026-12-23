---
name: posthog-session-search
description: >
  PostHog session search and playlist API patterns. Use this skill when:
  searching for session recordings by date, duration, or error count;
  fetching sessions from a PostHog playlist or collection; constructing
  page-focused session queries with event filters. Example trigger phrases:
  "find PostHog sessions", "search recordings from this playlist", "get
  sessions with console errors", "find sessions for this page",
  "list recordings from collection".
metadata:
  product_area: AI_TOOLS
  id: fd46d6c8-bb48-4a36-bf9f-7e31fa28cebd
  version: 2
---

# PostHog Session Search

Patterns for searching and fetching PostHog session recordings via MCP tools.

---

## Conventions

- **Default project ID**: `210078`
- **Replay URL format**: `https://us.posthog.com/project/{PROJECT_ID}/replay/{SESSION_ID}`
- **6-hour rule**: Only fetch sessions older than 6 hours. Recent sessions may
  not have replay data fully processed. Always set `dateTo` to at least
  `now() - INTERVAL 6 HOUR` (not "yesterday").

---

## Three Modes of Operation

### HogQL Passthrough Mode (highest priority — use when user supplies a raw query)

When the user's request contains a raw HogQL `SELECT` statement, run that query
**verbatim** via `posthog-official:execute-sql` without modifying it. Pass both
`query` and `context` (15–25 words). Results are capped at 500 rows.

**Detection**: the request text contains an embedded SQL SELECT block (look for
`SELECT ... FROM` patterns).

**Validation**: after running the query, verify that `session_id` is present as
a column in the results. If it is not, report the error and ask the user to add
`session_id` to the SELECT clause.

**Result mapping**: extract `session_id` values from result rows (skip nulls)
and build `session_metadata` from all other available columns keyed by
`session_id`.

Example columns that map to session metadata:

| Query column         | Metadata field     |
| -------------------- | ------------------ |
| `session_id`         | `session_id`       |
| `$start_timestamp`   | `start_time`       |
| `$end_timestamp`     | `end_time`         |
| `$session_duration`  | `duration_seconds` |
| `$pageview_count`    | `pageview_count`   |
| `$entry_current_url` | `entry_url`        |
| `$end_current_url`   | `exit_url`         |
| `$entry_pathname`    | `entry_pathname`   |

### Search Mode (Native HogQL — preferred for filter-based search)

Search for sessions using direct HogQL queries via `posthog-official:execute-sql`.
This is the preferred approach for search mode as it reduces external
dependencies and supports flexible filtering. Always pass `query` and `context`
(15–25 words). Results are capped at 500 rows.

See the **Session Search Queries** section in the `posthog-hogql-events` skill
for query templates, parameter defaults, page-focused search, and property
filter patterns.

**Quick reference — base query parameters**:

| Filter             | HogQL equivalent                                     |
| ------------------ | ---------------------------------------------------- |
| `dateFrom`         | `timestamp >= '{date_from}'` (default: 8 days ago)   |
| `dateTo`           | `timestamp < '{date_to}'` (default: now() - 6 hours) |
| `limit`            | `LIMIT {limit}`                                      |
| `durationMin`      | `HAVING duration_seconds >= {duration_min}`          |
| `durationMax`      | `HAVING duration_seconds <= {duration_max}`          |
| `consoleErrorsMin` | `HAVING console_error_count >= {console_errors_min}` |
| `eventFilters`     | `IN` subquery filtering by event + property          |
| `propertyFilters`  | `IN` subquery filtering by property key/value        |

Always omit `HAVING` clauses for unspecified parameters.

### Playlist Mode

Fetch sessions from a specific playlist/collection. In the PostHog UI,
playlists are called "collections."

**Step 1 -- Find the playlist** using `posthog-analyze:posthog_list_playlists`:

| Parameter   | Type              | Description                     |
| ----------- | ----------------- | ------------------------------- |
| `projectId` | string (required) | PostHog project ID              |
| `limit`     | integer           | Results per page (default: 100) |
| `offset`    | integer           | Pagination offset               |

Search through results to find a match by name (case-insensitive partial match),
numeric ID, or short ID.

**Step 2 -- Fetch sessions** using `posthog-analyze:posthog_get_playlist_recordings`:

| Parameter         | Type              | Description                                    |
| ----------------- | ----------------- | ---------------------------------------------- |
| `projectId`       | string (required) | PostHog project ID                             |
| `playlistId`      | string            | Playlist numeric ID (e.g., `"768403"`)         |
| `playlistShortId` | string            | Playlist short ID (e.g., `"5P0UpjlK"`)         |
| `playlistName`    | string            | Playlist name (case-insensitive partial match) |

Provide ONE of `playlistId`, `playlistShortId`, or `playlistName`.

---

## Page-Focused Search

When analyzing a specific page, detect the page path and set `page_focused = true`:

1. **Extract the page path** from the request or explicit `target_page` input
   (e.g., `/brand-portal/orders/{token}/order-fulfilment`, `/welcome/r/.*`)
2. **Convert path tokens to regex**: Replace `{token}`, `{bo_token}`, `{id}`
   with `.*`
   - Example: `/brand-portal/orders/{bo_token}/order-fulfilment` becomes
     `/brand-portal/orders/.*/order-fulfilment`
   - Patterns that already include regex metacharacters (e.g. `/welcome/r/.*`)
     are kept as-is.
3. Set `page_focused = true` and store the converted path as `target_page`.

`target_page` enables page focus even when `session_ids` are provided
explicitly (discovery steps are skipped, but page-focus parsing still runs).

This enables page-centered video rendering: processed rrweb events are clipped
around the target page visit before `rrvideo`. Sessions with no matching page
are skipped rather than rendered in full. For filtering sessions to a specific
page at search time, use HogQL passthrough mode with an appropriate `WHERE`
clause.

---

## Output Format

For each session returned, always include:

- `session_id`: The PostHog session identifier
- `replay_url`: Direct link (format: `https://us.posthog.com/project/210078/replay/{SESSION_ID}`)
- Key metadata fields (duration, start_time, console error count, etc.)

Keep outputs compact and machine-friendly. Avoid extended prose -- downstream
operations will interpret the data.
