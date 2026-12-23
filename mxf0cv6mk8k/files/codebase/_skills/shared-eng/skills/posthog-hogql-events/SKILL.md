---
name: posthog-hogql-events
description: >
  HogQL query patterns for retrieving PostHog session event data. Use when
  querying events for a specific session, analyzing page timing, or building
  session event timelines. Trigger phrases: "show me events for session X",
  "retrieve events for session [ID]", "analyze page timing for this session",
  "what events happened in session [ID]", "get the event timeline for session
  [ID]", "find pageviews in session [ID]", "query HogQL for session events".
metadata:
  product_area: AI_TOOLS
  id: 78586950-56ec-4685-a99a-a906228713d0
  version: 2
---

# PostHog HogQL Event Queries

Patterns for querying session event data from PostHog using HogQL.

**MCP tool**: `posthog-official:execute-sql`

Always pass both `query` (HogQL/SQL string) and `context` (15–25 word
explanation). Optional `truncate` defaults to true. The tool returns at most
**500 rows**; narrow filters or reduce `LIMIT` when results truncate.

---

## Common Event Types

| Event          | Description                          |
| -------------- | ------------------------------------ |
| `$pageview`    | Page navigation                      |
| `$pageleave`   | Page exit                            |
| `$autocapture` | Automatic click/interaction capture  |
| `$exception`   | JavaScript error                     |
| `$web_vitals`  | Performance metrics                  |
| Custom events  | Any event name not prefixed with `$` |

## Useful Properties

| Property                        | Description                         |
| ------------------------------- | ----------------------------------- |
| `properties.$current_url`       | Full URL where event occurred       |
| `properties.$pathname`          | Path portion of the URL             |
| `properties.$browser`           | User's browser                      |
| `properties.$device_type`       | Device type (Desktop, Mobile)       |
| `properties.$os`                | Operating system                    |
| `properties.$referrer`          | Referrer URL                        |
| `properties.$exception_message` | Error message (`$exception` events) |
| `properties.$exception_type`    | Error type (`$exception` events)    |

---

## Session Events Query Template

```sql
SELECT
  timestamp,
  event,
  distinct_id,
  properties.$current_url AS current_url,
  properties.$pathname AS pathname,
  properties.$browser AS browser,
  properties.$device_type AS device_type,
  properties.$exception_message AS exception_message,
  properties.$exception_type AS exception_type,
  properties
FROM events
WHERE properties.$session_id = '{session_id}'
  AND timestamp >= now() - INTERVAL {time_range}
ORDER BY timestamp ASC
LIMIT {limit}
```

Default `time_range`: `7 DAY`. Default `limit`: `500` (execute-sql row cap).

To filter by event type, add:

```sql
AND event IN ('$pageview', '$autocapture')
```

---

## Page-Focused Queries

When analyzing a specific page within a session:

1. Query all events for the session
2. Find events where `properties.$pathname` matches the target page
3. Identify `page_enter_timestamp`: first `$pageview` event for that page
4. Identify `page_exit_timestamp`: last event on that page (could be
   `$pageleave`, last `$autocapture`, or last event with that pathname before
   navigation away)
5. Calculate `page_duration_seconds`

These timestamps enable video builders to center videos around the page visit.

If the focus page is not found in the session:

- Return all events for context
- Set `page_enter_timestamp` and `page_exit_timestamp` to null
- Include a warning

---

## Error Handling

### Invalid or Unknown Session ID

If the query returns zero rows for a given `session_id`:

- Verify the session ID is correctly formatted (alphanumeric, no extra whitespace)
- Broaden the `time_range` (e.g. from `7 DAY` to `30 DAY`) — sessions older than
  the default window will appear empty
- Return an empty `results` array with a warning in `meta.warnings`:
  `"No events found for session {session_id}. Check session ID and time range."`

### Empty Results (Valid Session, No Matching Events)

If filtering by event type (`AND event IN (...)`) yields no rows:

- Return the unfiltered query results alongside a note explaining which filter
  was applied and that it matched nothing
- Suggest broadening or removing the event-type filter

### API / Query Timeout

If `posthog-official:execute-sql` times out or returns an error:

1. Reduce the `LIMIT` (e.g. `100` instead of `500`)
2. Narrow the `time_range` to `1 DAY` or `3 DAY`
3. Add a tighter event-type filter to reduce result set size
4. If the error persists, surface it in `meta.warnings` with the original error
   message and recommend the caller retry with a smaller scope

### Malformed Query / HogQL Syntax Error

If the API returns a syntax or parsing error:

- Double-check interpolated values (`session_id`, `time_range`, `limit`) for
  unescaped quotes or invalid identifiers
- Single-quote string literals; do not use double quotes inside HogQL strings
- Re-run the corrected query before returning results

---

---

## Session Search Queries

Use these HogQL patterns to search for sessions natively, replacing the
`posthog-analyze:posthog_search_recordings` MCP tool.

**MCP tool**: `posthog-official:execute-sql` (pass `query` and `context`)

### Base Session Search Query

Aggregate events by session to discover sessions matching search criteria:

```sql
SELECT
  properties.$session_id AS session_id,
  min(timestamp) AS start_time,
  max(timestamp) AS end_time,
  dateDiff('second', min(timestamp), max(timestamp)) AS duration_seconds,
  countIf(event = '$exception') AS console_error_count,
  count() AS event_count
FROM events
WHERE timestamp >= {date_from}
  AND timestamp < {date_to}
  AND properties.$session_id IS NOT NULL
  AND properties.$session_id != ''
GROUP BY session_id
HAVING duration_seconds >= {duration_min}
   AND duration_seconds <= {duration_max}
   AND console_error_count >= {console_errors_min}
ORDER BY start_time DESC
LIMIT {limit}
```

**Parameter defaults**:

- `date_from`: 8 days ago (to satisfy the 6-hour rule with margin)
- `date_to`: `now() - INTERVAL 6 HOUR`
- `duration_min`: `0`
- `duration_max`: `86400` (24 hours)
- `console_errors_min`: `0`
- `limit`: `100`

Omit `HAVING` clauses for parameters that are not specified.

### Filtering by Event Type (Page-Focused Search)

To find sessions where a specific event occurred (e.g., `$pageview` on a
given path), use a `JOIN` or `IN` subquery:

```sql
SELECT
  properties.$session_id AS session_id,
  min(timestamp) AS start_time,
  max(timestamp) AS end_time,
  dateDiff('second', min(timestamp), max(timestamp)) AS duration_seconds,
  countIf(event = '$exception') AS console_error_count,
  count() AS event_count
FROM events
WHERE timestamp >= {date_from}
  AND timestamp < {date_to}
  AND properties.$session_id IN (
    SELECT DISTINCT properties.$session_id
    FROM events
    WHERE event = '$pageview'
      AND match(properties.$pathname, '{pathname_regex}')
      AND timestamp >= {date_from}
      AND timestamp < {date_to}
  )
  AND properties.$session_id IS NOT NULL
  AND properties.$session_id != ''
GROUP BY session_id
ORDER BY start_time DESC
LIMIT {limit}
```

Replace `{pathname_regex}` with the regex pattern (e.g.,
`/brand-portal/orders/.*/order-fulfilment`). Path tokens like `{token}`,
`{bo_token}`, `{id}` should be converted to `.*` before constructing the
query.

### Filtering by Property

To filter sessions by an event property (e.g., only Desktop device sessions):

```sql
AND properties.$session_id IN (
  SELECT DISTINCT properties.$session_id
  FROM events
  WHERE properties.{property_key} = '{property_value}'
    AND timestamp >= {date_from}
    AND timestamp < {date_to}
)
```

### Output Mapping

Map HogQL results to the standard session metadata format:

| HogQL column          | Session metadata field |
| --------------------- | ---------------------- |
| `session_id`          | `session_id`           |
| `start_time`          | `start_time`           |
| `duration_seconds`    | `duration`             |
| `console_error_count` | `console_errors`       |
| `event_count`         | `event_count`          |

Always include `replay_url` derived from `session_id`:
`https://us.posthog.com/project/210078/replay/{session_id}`

---

## Output Format

- **Query**: HogQL query executed (fenced block)
- **Results**: JSON array of events with timestamp, event name, and properties
- **Meta**:
  - `session_id`
  - `replay_url`: `https://us.posthog.com/project/{PROJECT_ID}/replay/{SESSION_ID}`
  - `event_count`
  - `session_duration` (first to last event)
  - `event_type_breakdown` (count per event type)
  - `page_enter_timestamp` (if page-focused)
  - `page_exit_timestamp` (if page-focused)
  - `page_duration_seconds` (if page-focused)
  - `warnings`
