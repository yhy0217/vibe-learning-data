---
name: datadog-logs-by-entity-token
description: >
  Fetch and summarize Datadog logs for one retailer, brand, or user token (r_..., b_..., u_...) to debug
  what that customer hit. Use when someone gives a retailer/brand/user token and asks for its errors,
  warnings, logs, or recent activity, or mentions @session.retailer.token / @session.brand.token /
  @session.user.token.
metadata:
  product_area: OBSERVABILITY
  id: 5d0952d4-03a4-4bb1-aebc-60817e1b3dda
  version: 1
---

# Datadog logs by retailer, brand, or user token

Given a token, return the logs emitted while that customer's session was active, then the logs that
mention the token from other contexts. Uses the Datadog MCP (`search_datadog_logs`,
`analyze_datadog_logs`). Before the first `analyze_datadog_logs` call, load its SQL guide with the
Datadog MCP's `load_datadog_skill` tool (`skill_name: "datadog/ddsql"`).

This skill is the entry point for a token-scoped investigation. For general log searches that are not
about one customer, use `datadog-search-logs`.

## Inputs

| Input       | Default                                                          |
| ----------- | ---------------------------------------------------------------- |
| Token       | required                                                         |
| Time window | the user's window if given, otherwise `now-2d` to `now`          |
| Statuses    | `info OR warn OR error` for activity; `warn OR error` for triage |

Pass the same `from` / `to` on every `search_datadog_logs` and `analyze_datadog_logs` call, including
the `trace_id:` follow-ups. A call that omits them searches the tool's short default window and
undercounts against step 1. For an incident last week or 10 days ago, send that full range; Flex only
searches the window you pass.

Map the token prefix to the session attribute:

| Prefix | Entity   | Session attribute         |
| ------ | -------- | ------------------------- |
| `r_`   | Retailer | `@session.retailer.token` |
| `b_`   | Brand    | `@session.brand.token`    |
| `u_`   | User     | `@session.user.token`     |

The attribute is a dotted path. `@session:retailer_token:...` and `@session.retailer_token` match nothing.
If the prefix is something else, skip to step 4 (plain-text search).

The **session filter** used in steps 1–3 is:

```text
@session.<entity>.token:<token> -@session.user.is_employee:true
```

Employees acting on the customer's account (admin tools, impersonation) carry the customer's token on
their session too; the negation keeps those out of the customer's own errors.

For a `u_` token, check first whether that user is an employee, since the filter would then match
nothing:

```text
analyze_datadog_logs
  filter:        @session.user.token:<token>
  storage_tier:  flex_and_indexes
  from / to:     <window>
  extra_columns: [{ name: "@session.user.is_employee", type: "varchar" }]
  sql_query:     SELECT "@session.user.is_employee" AS is_employee, COUNT(*) AS cnt FROM logs
                 GROUP BY "@session.user.is_employee"
```

Values are the strings `"true"` and `"false"`.

- **Only `"true"`:** the user is staff. Drop the negation for steps 1–3 and say so in the verdict.
- **Both:** keep the negation for steps 1–3, and note the `"true"` count in the verdict as logs
  excluded as staff sessions.
- **Only `"false"`, empty, or null:** keep the negation.

## Critical: query Flex Logs

Pass `storage_tier: "flex_and_indexes"` on every `search_datadog_logs` and `analyze_datadog_logs` call
in this skill. A customer investigation needs complete counts, and a hot-only query over an older
window undercounts without returning zero. The `datadog-search-logs` skill covers hot retention and
when Flex is needed in general. Use the `logs_explorer_url` from the MCP response, which already
includes `storage=flex_tier`.

## Procedure

### 1. Size the result set

Count by status and service before pulling raw logs. Brands can emit thousands of warnings per day;
small retailers may have a few dozen logs total.

```text
analyze_datadog_logs
  filter:       <session filter> status:(info OR warn OR error)
  storage_tier: flex_and_indexes
  from / to:    <window>
  sql_query:    SELECT status, service, COUNT(*) AS cnt FROM logs GROUP BY status, service ORDER BY cnt DESC
```

The warn/error total is the sum of `cnt` over every `warn` and `error` row across all services, not
any single row. A brand with 50 warnings in each of 40 services has 2,000.

### 2. Pull errors and warnings

Both branches use the same session filter, tier, and window:

```text
search_datadog_logs
  query:        <session filter> status:(warn OR error)
  storage_tier: flex_and_indexes
  from / to:    <window>
```

- **Warn/error total of 200 or fewer:** add `limit: 200` and `extra_fields: ["error*", "http*"]` to see the
  request path, status code, and exception.
- **More than 200:** add `use_log_patterns: true` and `pattern_group_by: ["service", "status"]`.
  Patterns collapse messages that embed IDs (`Product p_... is not a Display product.`), which a SQL
  `GROUP BY message` splits into many rows. For error stacks, set
  `clustering_pattern_field: "@error.message"`. Without the session filter, patterns cluster every
  customer's logs.

Always list `status:error` first, then `warn`.

### 3. Reconstruct activity (only when asked for "logs" or "activity")

Group the session's `info`, `warn`, and `error` logs into bursts by `trace_id` and timestamp. One
trace is one user request fanned out across services (for example a home page load touching
`backend-web`, `search-web`, `layout-web`, `carts-web`). Background workers such as
`shop-integration-worker` also carry the session attribute when they process a job the customer
triggered.

Every call below uses `<session filter> status:(info OR warn OR error)`, `storage_tier:
flex_and_indexes`, and the window, unless it narrows the window as stated. Use step 1's total across
all three statuses, with the same 200 cutoff as step 2:

- **200 or fewer:** call `search_datadog_logs` with `limit: 200`, then group the rows.
- **More than 200:** a raw pull is truncated. Rank minutes by volume with `analyze_datadog_logs`:

  ```sql
  SELECT DATE_TRUNC('minutes', timestamp) AS minute, COUNT(*) AS cnt
  FROM logs
  GROUP BY DATE_TRUNC('minutes', timestamp)
  ORDER BY cnt DESC
  LIMIT 3
  ```

  For each of those minutes, set `from` / `to` to one minute either side, merging windows that
  overlap into one range, and call `search_datadog_logs` once per range. A single busy minute can still hold several hundred logs, so apply step 2's
  cutoff again: `limit: 200` at or under 200, log patterns above it.

To expand one request, call `search_datadog_logs` with `trace_id:<id>` instead of the session filter,
the same tier, and the window. Not every service attaches the session to every log, so this can
surface logs that step 2 missed.

### 4. Plain-text search for related errors outside the session

```text
search_datadog_logs
  query:        <token> status:(error OR warn) -@session.<entity>.token:<token> -@session.user.is_employee:true
  storage_tier: flex_and_indexes
  from / to:    <window>
```

The `-@session.<entity>.token:<token>` term drops the session logs already covered in steps 1–2. For a
token with an unrecognized prefix there is no session attribute, so leave that term out.

The token is a whole word, so free text matches it in URLs, event payloads, and messages. Results here
include:

- Async consumers that process events keyed by the token (for example DynamoDB stream consumers).
- Cross-service calls where the token is a request parameter (`?retailer_token=r_...`).

Report these separately. They are about the customer but were not caused by the customer's session.

Employee sessions (admin tools, impersonation) are excluded here and in steps 1–3. Only when the
question is what staff did on the account, run `<token> @session.user.is_employee:true` with the same
tier and window, and report it as a separate "Staff activity" section.

### 5. Other sources

- **APM spans:** spans generally do not carry `@session.*` attributes. Take `trace_id` values from the
  logs and inspect those traces instead of searching spans by token.
- **RUM:** RUM events do not carry `@session.retailer.token` or `@session.brand.token`. If browser errors
  matter, get the user token from `@session.user.token` on a log and search RUM by user ID, confirming
  the attribute name on a sample event first.

## Session attribute shape

Useful for filtering and for `extra_fields` (request `session*`):

```yaml
session:
  retailer: { token: r_... } # or brand: { token: b_..., is_hvhp: "true" }
  user:
    token: u_...
    is_admin: "false"
    is_employee: "false"
    logged_in: "true"
    type: USER
  authz:
    allowed: "true"
    credential_type: COOKIE
    performed_by: UserRoles
    checks: { ... }
  write_mode: WRITE_MODE_RW
  id: "<session id>"
```

`@usr.id` holds the same user token as `@session.user.token`.

## Output format

Lead with a one-line verdict: error count, warning count, whether anything looks broken, and any
staff-session logs excluded by the employee check. Then
these sections, in this order:

- **Errors and warnings from the session** (always): a table with time (or first/last seen), service,
  message or pattern, count, and request path. Add a short note on user impact, for example whether
  the request still returned 200.
- **Activity timeline** (only when asked for logs or activity): one row per burst or trace, with the
  services involved and what the user was doing.
- **Related errors outside the session** (always): from step 4. If it found nothing, say so in one
  line.
- **Staff activity** (only when asked what staff did): employee-session logs from step 4.
- **Logs Explorer link** (always): for the main query.

Omit a conditional section entirely when it does not apply.

Do not paste raw log bodies. Search and recommendation logs can embed hundreds of product tokens;
summarize them.
