# Snowflake Query Templates

Run these with whichever Snowflake SQL query tool is available in your environment. See the
`snowflake-investigation` skill for general table-routing and Entity Change Log conventions;
these templates are specific to financial validation triage.

**Wrap the live validator SQL.** Paste the checked-in `.sql` from datascience, substitute
only `{{ data_interval_start }}` / `{{ data_interval_end }}` (and add a grain-key filter
for Phase 2). **Strip a trailing statement delimiter** (`;`) from the pasted SQL before
closing the `WITH` / subquery `)` — leaving it in terminates the inner statement and
breaks the wrap. Do not rewrite joins, filters, sign conventions, or diff expressions
from memory. Do not drop validator predicates to "see more rows." A fingerprint query
used to explain _root cause_ is allowed later, but it is **not** the cluster, bisect, or
impact figure.

## 1. Reproduce for specific keys (Phase 2)

Paste the validator SQL (delimiter stripped), keep the failure condition, and add a
filter for the alerted keys on the grain column the validator already selects:

```sql
WITH validator_result AS (
  -- verbatim validator SQL; only interval params substituted; no trailing semicolon
)
SELECT *
FROM validator_result
WHERE <grain_column> IN ('<token1>', '<token2>');
```

Once the wrap reproduces, pull the **source rows for this validator's grain** so Phase 3
can classify. Do not always run the five brand-order dumps below.

| Grain (from the validator / `validator-index.md`) | Source rows to pull                                                                              |
| ------------------------------------------------- | ------------------------------------------------------------------------------------------------ |
| `brand_order_token` / brand order                 | Brand order + invoices/items + events/items keyed on that token (example SQL below)              |
| `payment_token`                                   | `PAYMENTS.PAYMENTS` and `PAYMENTS.FINANCIAL_EVENTS` for that payment token                       |
| issue-report / `ir_token`                         | `PRODUCTION.BRAND_ORDER_ISSUE_REPORTS` and events matched the way the validator SQL matches them |
| return order                                      | `PRODUCTION.RETURN_ORDERS` and the corresponding financial events                                |
| membership / ads payment                          | The membership or ads payment row plus `PAYMENTS.FINANCIAL_EVENTS` for that token                |

Use predicates that match the grain. Joining everything on `brand_order_token` for a
payment- or IR-grained check returns empty or unrelated rows.

Brand-order invoice/event example only (skip this block unless the grain is a brand
order):

```sql
SELECT TOKEN, ID, STATE, BRAND_TOKEN, RETAILER_TOKEN, CREATED_AT, UPDATED_AT
FROM ANALYTICS.PRODUCTION.BRAND_ORDERS
WHERE TOKEN = '<brand_order_token>';

SELECT *
FROM ANALYTICS.PAYMENTS.FINANCIAL_INVOICES
WHERE root_entity_token = '<brand_order_token>'
ORDER BY created_at;

SELECT fii.*, fi.STATE AS invoice_state, fi.DEBT_DIRECTION, fi.LIABLE_ENTITY_TOKEN
FROM ANALYTICS.PAYMENTS.FINANCIAL_INVOICE_ITEMS fii
JOIN ANALYTICS.PAYMENTS.FINANCIAL_INVOICES fi
  ON fii.INVOICE_TOKEN = fi.TOKEN
WHERE fi.root_entity_token = '<brand_order_token>'
ORDER BY fi.created_at, fii.ITEM_TYPE;

SELECT fe.*, cfg.event_group, cfg.inverse_sign
FROM ANALYTICS.PAYMENTS.FINANCIAL_EVENTS fe
LEFT JOIN ANALYTICS.CORE_VALUE.FINANCIAL_EVENT_STRUCTURED_CONFIG cfg
  ON cfg.event_type = fe.event_type
WHERE fe.brand_order_token = '<brand_order_token>'
ORDER BY fe.created_at;

SELECT * FROM ANALYTICS.PAYMENTS.FINANCIAL_EVENT_ITEMS
WHERE financial_event_id IN (
  SELECT id FROM ANALYTICS.PAYMENTS.FINANCIAL_EVENTS WHERE brand_order_token = '<brand_order_token>'
);
```

When comparing the two item-level tables, note that the type values do **not** share a
vocabulary: invoice items use `FINANCIAL_INVOICE_ITEMS.ITEM_TYPE` in (`SHIPPING`, `TAX`),
while event items use `FINANCIAL_EVENT_ITEMS.EVENT_ITEM_TYPE` in (`SHIPMENT`, `TAX_ITEM`).
Matching on the wrong column or the wrong literal produces a phantom "missing item"
mismatch.

## 2. Cluster check — is this key isolated or part of a pattern? (Phase 4)

Widen **only** the interval parameters (e.g. last 90 days). Keep every other predicate.
Wrap the validator as a subquery. **Do not add a timestamp (or any other column) that the
validator result does not already select** — a passthrough from an inner CTE can split one
failing key across many rows and inflate day counts.

If the result already has a timestamp at the same grain as the failing key:

```sql
WITH validator_result AS (
  -- verbatim validator SQL; interval params only; no trailing semicolon
)
SELECT
  DATE_TRUNC('day', <timestamp already on the result grain>) AS day,
  COUNT(*) AS affected_count
FROM validator_result
GROUP BY 1
ORDER BY 1;
```

If it does not, skip per-day grouping. Report `COUNT(*)` (or `COUNT(DISTINCT <grain>)` if
the result is not already one row per key) over the widened window.

A count that's flat/isolated (1-2 keys total, no shared day/brand) supports "one-off." A
count that steps up sharply on a given day and stays elevated supports "systemic, started
around that day."

## 3. Bisect the start date (Phase 4, Branch B)

Binary-search by substituting narrower interval bounds into the **same** wrapped
validator SQL. Do not add an extra `WHERE created_at BETWEEN ...` that the validator
does not already apply — that silently changes the population.

```sql
WITH validator_result AS (
  -- verbatim validator SQL; data_interval_* set to this bisect window; no trailing semicolon
)
SELECT COUNT(*) AS affected_count
FROM validator_result;
```

Once you have a day-level bracket, pull the earliest affected record **only if** a
timestamp already exists on the result grain. Do not join or passthrough a timestamp to
make this query possible.

```sql
WITH validator_result AS (
  -- verbatim validator SQL; window covering the bracket; no trailing semicolon
)
SELECT <grain_column>, <timestamp already on the result grain>
FROM validator_result
ORDER BY <timestamp already on the result grain> ASC
LIMIT 1;
```

If there is no such timestamp, use the earliest bisect window that still returns
`affected_count > 0` as the start bound.

## 4. Impact sizing (Phase 4, Branch B)

Impact numbers come from aggregating the wrapped validator result. Never reconstruct a
diff such as `ABS(invoice) - ABS(events)` from emission logic, and never use a
root-cause fingerprint query as the impact figure.

```sql
WITH validator_result AS (
  -- verbatim validator SQL; no trailing semicolon
  -- set data_interval_start = suspected start (or earliest cluster day)
  -- set data_interval_end = now
)
SELECT
  COUNT(*) AS affected_row_count,
  MIN(<timestamp already on the result grain>) AS earliest,
  MAX(<timestamp already on the result grain>) AS latest
FROM validator_result;
```

Omit `MIN`/`MAX` when the result has no timestamp at that grain; report row count and
the substituted window instead.

Dollar impact — **only** when the validator's final SELECT already emits an explicit
**discrepancy / diff** column (the quantity the failure condition compares to a
threshold). Do **not** sum invoice amount, event amount, payment amount, or any other
gross value; that overstates impact. Use the diff column's name from the live `.sql`:

```sql
WITH validator_result AS (
  -- same wrapped validator SQL as the count query above; no trailing semicolon
)
SELECT
  COUNT(*) AS affected_row_count,
  <currency_column> AS currency,
  SUM(ABS(<validator_diff_column>)) AS total_abs_diff_minor
FROM validator_result
GROUP BY currency;
```

Include `currency` / `GROUP BY` only when the validator already selects currency. If
there is no currency column, omit both. If rows span currencies and the validator does
not expose currency, report row count only and say dollar totals cannot be produced
without changing the validator SQL.

If there is no discrepancy column, stop at affected row count and date range.

Completeness validators (missing/duplicate event) — affected row count and date range
only. Do not invent a dollar impact.

Always report the substituted window bounds with the numbers. Flag that some rows may
have self-healed since the last DAG run if you have not confirmed each key is still
failing.

A separate fingerprint query (order state, endpoint, missing idempotence token) may
explain _why_ keys fail. Label it **root-cause population**, not impact.
