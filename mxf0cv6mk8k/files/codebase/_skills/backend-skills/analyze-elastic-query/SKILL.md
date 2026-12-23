---
name: analyze-elastic-query
description: >
  Analyzes Elasticsearch query performance for a specific RETRIEVAL_PURPOSE (retrieval surface) and
  QUERY_NAMES to find optimizations that reduce p95 latency. Queries production data from the
  ANALYTICS.KINESIS.ELASTICSEARCH_QUERIES Snowflake table and correlates with Datadog
  QuerySearcher.search span metrics. Use this skill whenever someone wants to investigate slow
  Elasticsearch queries, reduce p95 latency for a specific surface or query type, analyze
  QUERY_JSON for optimization opportunities, understand timeout rates, or investigate why
  ES queries are slow for a given RETRIEVAL_PURPOSE and QUERY_NAME. Trigger for phrases like
  "analyze ES queries", "optimize elasticsearch", "reduce p95 for search", "why are my
  queries slow", "investigate query performance", "ES timeout analysis", or any request
  involving Elasticsearch query performance investigation for a specific surface/query type.
metadata:
  id: 04255f29-10ed-40df-8e90-97f27a6892cb
  version: 4
  product_area: SEARCH_INFRASTRUCTURE
---

# Elasticsearch Query Performance Analysis

This skill identifies optimization opportunities to reduce p95 latency for a specific
class of Elasticsearch queries. It combines Snowflake query telemetry with Datadog
production span metrics to build a data-driven picture of where time is being lost and
why, then produces concrete, ranked recommendations.

---

## Query Shape Concept

A **query shape** is the structural skeleton of an Elasticsearch query with all
condition values removed. The shape preserves the full clause hierarchy
(bool/must/filter/should, knn, aggs, sort, etc.) while replacing leaf values with
typed placeholders. The resulting tree is context-free and can be used to group
executions regardless of the specific tokens, IDs, or numeric values involved.

**Value-stripping rules (apply when computing a shape from a QUERY_JSON sample):**

| Clause type                           | Original                                  | Shape                                       |
| ------------------------------------- | ----------------------------------------- | ------------------------------------------- |
| `term`                                | `"term": {"brandToken": "tt_2d79auvsp2"}` | `"term": {"brandToken": "__value__"}`       |
| `terms`                               | `"terms": {"tokens": ["tt_a", "tt_b"]}`   | `"terms": {"tokens": ["__values__"]}`       |
| `match` / `match_phrase`              | `"match": {"name": {"query": "candle"}}`  | `"match": {"name": {"query": "__value__"}}` |
| `range` (`gte`, `lte`, `gt`, `lt`)    | `"range": {"price": {"gte": 10}}`         | `"range": {"price": {"gte": "__num__"}}`    |
| `knn.query_vector`                    | `"query_vector": [0.1, 0.2, ...]`         | `"query_vector": "__vector__"`              |
| Any array of token/ID strings         | `["tt_abc", "tt_def"]`                    | `["__values__"]`                            |
| Boolean flags that are _parameters_   | `"track_total_hits": true`                | keep as-is (structural, not a value)        |
| Numeric parameters (`k`, `size`, ...) | `"k": 10`                                 | keep as-is (structural, not a filter value) |

**Key invariant**: For a given `{ RETRIEVAL_PURPOSE, RETRIEVAL_TARGET, RETRIEVAL_STRATEGY, QUERY_NAME }`
tuple, all executions follow the same code path and therefore produce the **same shape**.
If the sampled queries for a tuple produce more than one distinct shape, it means the query
builder has conditional branches (optional clauses added/removed based on request context).
Each distinct shape represents one execution branch.

**Why shapes matter for performance analysis:**

- They distinguish _structural_ latency drivers (a clause is present vs absent) from
  _value-based_ latency drivers (a filter value matches many more documents than usual).
- A shape diff between slow and fast queries pinpoints the exact clause or parameter
  difference that causes the regression.
- When slow and fast queries share the _same_ shape, the cause is data skew or filter
  cardinality — not query structure — and the focus shifts to which filter values expand
  the document set.
- Aggregating performance by shape (rather than raw query) makes it possible to measure
  the p95 impact of each structural branch independently.

---

## Inputs

Parse these from `$ARGUMENTS`:

- **RETRIEVAL_PURPOSE** (required) — the retrieval surface, constrained to `RetrievalPurpose`
  enum values (e.g. `HOME_FEED_EMAIL`, `BRAND_PORTAL`, `OMNISEARCH_V2`)
- **QUERY_NAMES** (required) — one or more logical query names to analyze, comma-separated
  (e.g. `PRODUCT_KNN_QUERY`, `CATEGORY_FILTER_QUERY`)
- **RETRIEVAL_STRATEGY** (optional, default `PRIMARY`) — which retrieval strategy to analyze;
  possible values: `PRIMARY` (organic traffic), `ADS` (promoted listings), `MULTI_OBJECTIVE`
- **RETRIEVAL_TARGET** (optional, default `RESULTS`) — whether to analyze queries that fetch
  documents or generate filter counts; possible values: `RESULTS` (document retrieval),
  `FILTERS` (facet/aggregate queries)

**CRITICAL — column case**: `RETRIEVAL_PURPOSE`, `RETRIEVAL_STRATEGY`, and `RETRIEVAL_TARGET`
all store values in **UPPERCASE** (e.g., `HOME_FEED_EMAIL`, `PRIMARY`, `RESULTS`). Use the
values as-is when inserting them into SQL queries. Using the wrong case returns zero rows
with no error.

**Analysis window is fixed at 1 hour**: High-volume surfaces produce 100K–500K+ rows per
day. Restricting to the last full hour keeps result sets small enough to avoid MCP proxy
502 timeouts. Do not expand the window regardless of user request.

## Phase 0: Pre-flight — Connectivity and Argument Resolution

Run all steps in this phase **before** starting any analysis. Steps 0b and 0c resolve
missing required arguments interactively using Snowflake data — always run them
sequentially (never in parallel).

### 0. Announce resolution plan for missing arguments

Before checking connectivity, parse the provided arguments. If **RETRIEVAL_PURPOSE is not
provided**, announce the plan to the user immediately before doing anything else:

> RETRIEVAL_PURPOSE is required. I'll query the Snowflake table for distinct
> RETRIEVAL_PURPOSE values from the last hour, ordered by query volume, and present them
> to you so you can choose one before analysis begins.

If **QUERY_NAMES is also not provided**, include it in the same announcement:

> QUERY_NAMES is also required. After you select a RETRIEVAL_PURPOSE, I'll query for the
> available QUERY_NAMEs for that surface and present them for selection.

Announce the plan **before** step 0a so the user understands the intended flow even if
Snowflake connectivity fails. Do **not** proceed to Phase 1 until both arguments are
resolved.

### 0a. Test Snowflake connectivity (required)

**Pre-check**: Before issuing any SQL, verify that `mcp__claude_ai_Snowflake_Internal__snowflake_query`
appears in your available tools. If it is **not** listed, stop immediately and tell the user:

> The Snowflake MCP server is not available in this environment. This skill requires
> Snowflake access to run. Please ensure the Snowflake MCP server is configured and
> try again.

Do **not** provide SQL queries for the user to run manually, offer an "analysis framework",
or attempt any workaround — just report the missing tool and stop.

```sql
SELECT CURRENT_TIMESTAMP() AS now
```

Call `mcp__claude_ai_Snowflake_Internal__snowflake_query` with this query and
`database: "ANALYTICS"`.

- **Success** (`success: true`) → proceed to 0b.
- **502 / connection error** → stop immediately. Tell the user:

  > The Snowflake MCP proxy is currently unavailable (502 Bad Gateway).
  > This is a platform-level outage. Please try again in a few minutes.

  Do **not** attempt any further queries.

- **SQL error** → investigate; the proxy is up but credentials or permissions may be wrong.

**Warm-up pattern**: If a Phase 1 query returns "connection lost" (not a hard 502), the
Snowflake warehouse was sleeping and killed the connection before returning results.
Send `SELECT CURRENT_TIMESTAMP() AS now` again to re-establish the connection, then
immediately retry the failed data query. This usually succeeds on the second attempt.

### 0b. Resolve RETRIEVAL_PURPOSE (if not provided)

Skip this step if RETRIEVAL_PURPOSE was already supplied in `$ARGUMENTS`.

Query the last 1 hour of data for distinct `RETRIEVAL_PURPOSE` values, ordered by volume
so the user sees the busiest surfaces first:

```sql
SELECT
  RETRIEVAL_PURPOSE,
  COUNT(*) AS query_count
FROM ANALYTICS.KINESIS.ELASTICSEARCH_QUERIES
WHERE CREATED_AT >= DATEADD(hour, -1, CURRENT_TIMESTAMP())
  AND RETRIEVAL_PURPOSE IS NOT NULL
GROUP BY RETRIEVAL_PURPOSE
ORDER BY query_count DESC;
```

Present the results as a numbered list and ask the user to choose one, for example:

> Which RETRIEVAL_PURPOSE would you like to analyze? (last 1 hour, ordered by volume)
>
> 1. HOME_FEED (12,345,678 queries)
> 2. OMNISEARCH (8,901,234 queries)
> 3. BRAND_PORTAL (1,234,567 queries)
>    …
>
> Enter a number or type the value directly.

**Wait for the user's response** before continuing to 0c. Do not proceed until
RETRIEVAL_PURPOSE is confirmed.

### 0c. Resolve QUERY_NAMES (if not provided)

Skip this step if QUERY_NAMES was already supplied in `$ARGUMENTS`.

With RETRIEVAL_PURPOSE now resolved, query for distinct `QUERY_NAME` values for that
surface, filtered by the resolved `RETRIEVAL_STRATEGY` and `RETRIEVAL_TARGET` so the
list is scoped to what will actually be analyzed:

```sql
SELECT
  QUERY_NAME,
  COUNT(*)                                                                       AS query_count,
  ROUND(PERCENTILE_CONT(0.75) WITHIN GROUP (ORDER BY QUERY_RUNNING_TIME), 0)   AS p75_ms,
  ROUND(PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY QUERY_RUNNING_TIME), 0)   AS p95_ms,
  ROUND(PERCENTILE_CONT(0.99) WITHIN GROUP (ORDER BY QUERY_RUNNING_TIME), 0)   AS p99_ms
FROM ANALYTICS.KINESIS.ELASTICSEARCH_QUERIES
WHERE RETRIEVAL_PURPOSE  = '{RETRIEVAL_PURPOSE}'
  AND RETRIEVAL_STRATEGY = '{RETRIEVAL_STRATEGY}'
  AND RETRIEVAL_TARGET   = '{RETRIEVAL_TARGET}'
  AND CREATED_AT         >= DATEADD(hour, -1, CURRENT_TIMESTAMP())
  AND QUERY_NAME         IS NOT NULL
GROUP BY QUERY_NAME
ORDER BY query_count DESC;
```

Present the results as a numbered list and ask the user to choose one or more:

> Which QUERY_NAME(s) would you like to analyze for {RETRIEVAL_PURPOSE}?
>
> | #   | QUERY_NAME            | Queries (1h) | p75 ms | p95 ms | p99 ms |
> | --- | --------------------- | ------------ | ------ | ------ | ------ |
> | 1   | PRODUCT_KNN_QUERY     | 5,678,901    | 120    | 450    | 980    |
> | 2   | CATEGORY_FILTER_QUERY | 1,234,567    | 85     | 310    | 720    |
>
> …
>
> Enter one or more numbers (comma-separated) or type the values directly.

**Wait for the user's response** before continuing to Phase 1. Do not proceed until
QUERY_NAMES is confirmed.

### 0d. Test Datadog connectivity (optional)

Datadog is used only for Phase 3 and is not required for the core analysis.
Skip the health check for Datadog; simply note in the Phase 3 section of the report
if the Datadog MCP tools are unavailable when you reach that phase.

---

## MCP Server Reference

This skill requires:

1. **Snowflake MCP** — `mcp__claude_ai_Snowflake_Internal__snowflake_query`
   For querying `ANALYTICS.KINESIS.ELASTICSEARCH_QUERIES`

2. **Datadog MCP** — `mcp__datadog-official__aggregate_spans` and/or
   `mcp__datadog-official__search_datadog_spans`
   For production QuerySearcher.search span metrics (optional).
   Always call `mcp__datadog-official__load_datadog_skill` with `skill_name: "datadog/traces"`
   before issuing any span queries.

---

## Table Schema Reference

Verified column names for `ANALYTICS.KINESIS.ELASTICSEARCH_QUERIES`:

| Column                 | Type          | Notes                                                                                                                                                                                                                                                                                                                                                                            |
| ---------------------- | ------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `REQUEST_ID`           | TEXT          | Unique per API request                                                                                                                                                                                                                                                                                                                                                           |
| `SOURCE`               | TEXT          | Surface invoking the query                                                                                                                                                                                                                                                                                                                                                       |
| `QUERY_NAME`           | TEXT          | Logical query name maps to [https://github.com/Faire/backend/blob/main/core/core-search/core-search-retrieval/core-search-retrieval-api/src/main/kotlin/com/faire/search/ElasticsearchQueryName.kt](https://github.com/Faire/backend/blob/main/core/core-search/core-search-retrieval/core-search-retrieval-api/src/main/kotlin/com/faire/search/ElasticsearchQueryName.kt) enum |
| `QUERY_RUNNING_TIME`   | NUMBER        | ms for the full ES HTTP request                                                                                                                                                                                                                                                                                                                                                  |
| `IS_TIMED_OUT`         | BOOLEAN       | True when ES timed out (note: underscore, not camelCase)                                                                                                                                                                                                                                                                                                                         |
| `QUERY_JSON`           | VARIANT       | Full query body sent to ES                                                                                                                                                                                                                                                                                                                                                       |
| `TOTAL_HITS`           | NUMBER        | Total hits from ES                                                                                                                                                                                                                                                                                                                                                               |
| `NUM_CANDIDATES`       | NUMBER        | Total ANN candidates                                                                                                                                                                                                                                                                                                                                                             |
| `NUM_VALID_CANDIDATES` | NUMBER        | ANN candidates passing post-filters                                                                                                                                                                                                                                                                                                                                              |
| `TOP_K`                | NUMBER        | Requested result count                                                                                                                                                                                                                                                                                                                                                           |
| `RATIO`                | FLOAT         | NUM_VALID_CANDIDATES / NUM_CANDIDATES                                                                                                                                                                                                                                                                                                                                            |
| `QUERY_ID`             | TEXT          | Unique per individual query execution                                                                                                                                                                                                                                                                                                                                            |
| `SPAN_ID`              | TEXT          | Datadog span ID (sampled)                                                                                                                                                                                                                                                                                                                                                        |
| `TRACE_ID`             | TEXT          | Datadog trace ID                                                                                                                                                                                                                                                                                                                                                                 |
| `OP`                   | TEXT          | Datadog OP                                                                                                                                                                                                                                                                                                                                                                       |
| `QUERY_STRING`         | TEXT          | Raw query string                                                                                                                                                                                                                                                                                                                                                                 |
| `CREATED_AT`           | TIMESTAMP_NTZ | Execution time                                                                                                                                                                                                                                                                                                                                                                   |
| `RETRIEVAL_PURPOSE`    | TEXT          | Clean version of `SOURCE` constrained to `RetrievalPurpose` enum values (maps to `RetrievalIntent.retrievalPurpose`)                                                                                                                                                                                                                                                             |
| `RETRIEVAL_STRATEGY`   | TEXT          | Strategy executing the query; maps to `RetrievalIntent.retrievalStrategy`. Values: `PRIMARY` (organic traffic), `ADS` (promoted listings), `MULTI_OBJECTIVE`                                                                                                                                                                                                                     |
| `RETRIEVAL_TARGET`     | TEXT          | Identifies the query purpose; maps to `RetrievalIntent.retrievalTarget`. Values: `RESULTS` (fetches actual documents), `FILTERS` (generates filter/facet/aggregate counts)                                                                                                                                                                                                       |

**MCP concurrency note**: Send Snowflake queries **sequentially** (one per message), not
in parallel. The MCP proxy does not support concurrent connections and will return 502
errors if multiple queries are issued in the same turn.

**VARIANT column warning**: Do not query `QUERY_JSON` with complex path expressions
(e.g., `QUERY_JSON:knn[0]:filter[0]:bool:must[0]:term:tradeZone:value`) in aggregation
queries. Extracting VARIANT paths requires a full table scan and reliably causes 502
timeouts on tables with 100K+ rows. Only access `QUERY_JSON` in LIMIT queries that
fetch at most 15 rows (as in Phases 3a and 3b).

---

## Phase 1: Baseline Performance Metrics

Run these Snowflake queries **sequentially** (one at a time).
Replace `{RETRIEVAL_PURPOSE}` and `{QUERY_NAMES_LIST}` (SQL `IN` list, e.g. `'Q1','Q2'`)
with the parsed values. Always pass `database: "ANALYTICS"`. All queries use a fixed
1-hour lookback window (`DATEADD(hour, -1, CURRENT_TIMESTAMP())`).

### 1a. Per-query-name percentile distribution

```sql
SELECT
  QUERY_NAME,
  COUNT(*)                                                                      AS query_count,
  SUM(CASE WHEN IS_TIMED_OUT THEN 1 ELSE 0 END)                                AS timeout_count,
  ROUND(SUM(CASE WHEN IS_TIMED_OUT THEN 1 ELSE 0 END) * 100.0 / COUNT(*), 2)   AS timeout_rate_pct,
  ROUND(PERCENTILE_CONT(0.50) WITHIN GROUP (ORDER BY QUERY_RUNNING_TIME), 0)   AS p50_ms,
  ROUND(PERCENTILE_CONT(0.75) WITHIN GROUP (ORDER BY QUERY_RUNNING_TIME), 0)   AS p75_ms,
  ROUND(PERCENTILE_CONT(0.90) WITHIN GROUP (ORDER BY QUERY_RUNNING_TIME), 0)   AS p90_ms,
  ROUND(PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY QUERY_RUNNING_TIME), 0)   AS p95_ms,
  ROUND(PERCENTILE_CONT(0.99) WITHIN GROUP (ORDER BY QUERY_RUNNING_TIME), 0)   AS p99_ms,
  ROUND(MAX(QUERY_RUNNING_TIME), 0)                                             AS max_ms
FROM ANALYTICS.KINESIS.ELASTICSEARCH_QUERIES
WHERE RETRIEVAL_PURPOSE   = '{RETRIEVAL_PURPOSE}'
  AND QUERY_NAME          IN ({QUERY_NAMES_LIST})
  AND RETRIEVAL_STRATEGY  = '{RETRIEVAL_STRATEGY}'
  AND RETRIEVAL_TARGET    = '{RETRIEVAL_TARGET}'
  AND CREATED_AT          >= DATEADD(hour, -1, CURRENT_TIMESTAMP())
GROUP BY QUERY_NAME
ORDER BY p95_ms DESC;
```

**What to capture**: Record p50/p75/p90/p95/p99 per QUERY_NAME. These are the baseline
targets — the goal is to understand what the p95 is now and what is driving it.

### 1b. Fan-out analysis (one-to-many QUERY_ID per REQUEST_ID)

```sql
SELECT
  QUERY_NAME,
  ROUND(AVG(queries_per_request), 2)                                             AS avg_fan_out,
  MAX(queries_per_request)                                                        AS max_fan_out,
  PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY queries_per_request)              AS p95_fan_out
FROM (
  SELECT
    QUERY_NAME,
    REQUEST_ID,
    COUNT(DISTINCT QUERY_ID) AS queries_per_request
  FROM ANALYTICS.KINESIS.ELASTICSEARCH_QUERIES
  WHERE RETRIEVAL_PURPOSE  = '{RETRIEVAL_PURPOSE}'
    AND QUERY_NAME         IN ({QUERY_NAMES_LIST})
    AND RETRIEVAL_STRATEGY = '{RETRIEVAL_STRATEGY}'
    AND RETRIEVAL_TARGET   = '{RETRIEVAL_TARGET}'
    AND CREATED_AT         >= DATEADD(hour, -1, CURRENT_TIMESTAMP())
  GROUP BY QUERY_NAME, REQUEST_ID
)
GROUP BY QUERY_NAME
ORDER BY avg_fan_out DESC;
```

**What to capture**: Fan-out > 1 means multiple ES queries are fired per user request.
High fan-out amplifies latency — if 10 queries run in parallel but the request waits
for the slowest, the p95 of the request is pulled toward the p95 of the worst execution.

### 1c. Result set size and candidate correlation

```sql
SELECT
  QUERY_NAME,
  ROUND(PERCENTILE_CONT(0.50) WITHIN GROUP (ORDER BY TOTAL_HITS), 0)            AS p50_total_hits,
  ROUND(PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY TOTAL_HITS), 0)            AS p95_total_hits,
  ROUND(PERCENTILE_CONT(0.50) WITHIN GROUP (ORDER BY NUM_CANDIDATES), 0)        AS p50_candidates,
  ROUND(PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY NUM_CANDIDATES), 0)        AS p95_candidates,
  ROUND(PERCENTILE_CONT(0.50) WITHIN GROUP (ORDER BY NUM_VALID_CANDIDATES), 0)  AS p50_valid_candidates,
  ROUND(PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY NUM_VALID_CANDIDATES), 0)  AS p95_valid_candidates,
  ROUND(PERCENTILE_CONT(0.50) WITHIN GROUP (ORDER BY TOP_K), 0)                 AS p50_top_k,
  ROUND(PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY TOP_K), 0)                 AS p95_top_k,
  ROUND(AVG(RATIO), 3)                                                           AS avg_valid_ratio,
  ROUND(CORR(TOTAL_HITS,           QUERY_RUNNING_TIME), 3)                      AS hits_time_corr,
  ROUND(CORR(NUM_CANDIDATES,       QUERY_RUNNING_TIME), 3)                      AS candidates_time_corr,
  ROUND(CORR(NUM_VALID_CANDIDATES, QUERY_RUNNING_TIME), 3)                      AS valid_candidates_time_corr,
  ROUND(CORR(RATIO,                QUERY_RUNNING_TIME), 3)                      AS ratio_time_corr,
  ROUND(CORR(TOP_K,                QUERY_RUNNING_TIME), 3)                      AS top_k_time_corr
FROM ANALYTICS.KINESIS.ELASTICSEARCH_QUERIES
WHERE RETRIEVAL_PURPOSE  = '{RETRIEVAL_PURPOSE}'
  AND QUERY_NAME         IN ({QUERY_NAMES_LIST})
  AND RETRIEVAL_STRATEGY = '{RETRIEVAL_STRATEGY}'
  AND RETRIEVAL_TARGET   = '{RETRIEVAL_TARGET}'
  AND CREATED_AT         >= DATEADD(hour, -1, CURRENT_TIMESTAMP())
  AND NOT IS_TIMED_OUT
GROUP BY QUERY_NAME;
```

**What to capture**:

- High `hits_time_corr` (> 0.3) → query lacks effective filtering; ES scores too many docs
- High `candidates_time_corr` → KNN/ANN candidate generation is the bottleneck
- Low `avg_valid_ratio` (e.g. < 0.5) → post-filters are rejecting most ANN candidates; the
  ANN pre-filter may be too broad. Consider tightening the kNN `filter` clause.
- High `top_k_time_corr` → performance scales with requested result size; cap `TOP_K` where possible
- `null` correlation values → the corresponding column is constant (zero variance); the
  correlation cannot be computed. This is diagnostic: it means that dimension does not vary
  and is not the driver of latency differences.

**Timed-out rows**: When `IS_TIMED_OUT = true`, ES returns no results — `TOTAL_HITS`,
`NUM_CANDIDATES`, and `NUM_VALID_CANDIDATES` are all 0. These rows are excluded from
RATIO and correlation computation automatically (division by zero / null), so aggregate
stats like `avg_valid_ratio` reflect only successful executions. Keep this in mind when
interpreting the numbers: a RATIO of 1.0 across the dataset does not mean timeouts are
not a problem — it means timed-out queries are invisible in that metric.

---

## Phase 2: Datadog Production Metrics

Use the Datadog MCP to retrieve production span metrics for `QuerySearcher.search`.
Run this phase immediately after Phase 1, before the expensive QUERY_JSON sampling in
Phase 3, so Datadog data is always collected even if later phases hit session limits.

### 2a. Query Datadog for span metrics

**Pre-step**: Before issuing any Datadog span query, call
`mcp__datadog-official__load_datadog_skill` with `skill_name: "datadog/traces"` to load
domain-specific guidance and recommended query patterns. Do this once at the start of Phase 2.

The base span filter for this surface is:

```text
env:production region:us-east-1 service:search-web resource_name:QuerySearcher.search
@query_searcher.search.retrieval_purpose:{RETRIEVAL_PURPOSE}
@query_searcher.search.retrieval_strategy:{RETRIEVAL_STRATEGY}
```

Replace `{RETRIEVAL_PURPOSE}` with the parsed purpose value and `{RETRIEVAL_STRATEGY}` with the
parsed strategy (default: `PRIMARY`).

Use `mcp__datadog-official__aggregate_spans` to retrieve p50/p95/p99 duration percentiles for
`QuerySearcher.search` spans, grouping by `resource_name`. Alternatively, use
`mcp__datadog-official__search_datadog_spans` for raw span samples if aggregate percentiles are
unavailable. Use the same 1-hour lookback window as the Snowflake queries.

Goals:

- Get p50/p95/p99 duration for `QuerySearcher.search` spans
- Compare against the Snowflake numbers — a large discrepancy may indicate the Snowflake table
  only captures a subset of executions (sampling)
- Identify the overall p95 trend over the same lookback window

---

## Phase 3: Slow vs Fast Query JSON Comparison

Run these **sequentially** (one at a time, same as Phase 1) to sample representative
QUERY_JSON from both ends of the latency distribution. This is the most important phase
for finding actionable query-level optimizations.

### 3a. Sample slow queries (above p90)

```sql
WITH percentiles AS (
  SELECT
    QUERY_NAME,
    PERCENTILE_CONT(0.90) WITHIN GROUP (ORDER BY QUERY_RUNNING_TIME) AS p90_ms
  FROM ANALYTICS.KINESIS.ELASTICSEARCH_QUERIES
  WHERE RETRIEVAL_PURPOSE  = '{RETRIEVAL_PURPOSE}'
    AND QUERY_NAME         IN ({QUERY_NAMES_LIST})
    AND RETRIEVAL_STRATEGY = '{RETRIEVAL_STRATEGY}'
    AND RETRIEVAL_TARGET   = '{RETRIEVAL_TARGET}'
    AND CREATED_AT         >= DATEADD(hour, -1, CURRENT_TIMESTAMP())
  GROUP BY QUERY_NAME
)
SELECT
  q.QUERY_ID,
  q.QUERY_NAME,
  q.QUERY_RUNNING_TIME,
  q.TOTAL_HITS,
  q.NUM_CANDIDATES,
  q.IS_TIMED_OUT,
  q.QUERY_JSON,
  q.SPAN_ID,
  q.TRACE_ID
FROM ANALYTICS.KINESIS.ELASTICSEARCH_QUERIES q
JOIN percentiles p ON q.QUERY_NAME = p.QUERY_NAME
WHERE q.RETRIEVAL_PURPOSE   = '{RETRIEVAL_PURPOSE}'
  AND q.QUERY_NAME          IN ({QUERY_NAMES_LIST})
  AND q.RETRIEVAL_STRATEGY  = '{RETRIEVAL_STRATEGY}'
  AND q.RETRIEVAL_TARGET    = '{RETRIEVAL_TARGET}'
  AND q.CREATED_AT          >= DATEADD(hour, -1, CURRENT_TIMESTAMP())
  AND q.QUERY_RUNNING_TIME  >= p.p90_ms
ORDER BY q.QUERY_RUNNING_TIME DESC
LIMIT 15;
```

### 3b. Sample fast queries (below p50)

```sql
WITH percentiles AS (
  SELECT
    QUERY_NAME,
    PERCENTILE_CONT(0.50) WITHIN GROUP (ORDER BY QUERY_RUNNING_TIME) AS p50_ms
  FROM ANALYTICS.KINESIS.ELASTICSEARCH_QUERIES
  WHERE RETRIEVAL_PURPOSE  = '{RETRIEVAL_PURPOSE}'
    AND QUERY_NAME         IN ({QUERY_NAMES_LIST})
    AND RETRIEVAL_STRATEGY = '{RETRIEVAL_STRATEGY}'
    AND RETRIEVAL_TARGET   = '{RETRIEVAL_TARGET}'
    AND CREATED_AT         >= DATEADD(hour, -1, CURRENT_TIMESTAMP())
  GROUP BY QUERY_NAME
)
SELECT
  q.QUERY_ID,
  q.QUERY_NAME,
  q.QUERY_RUNNING_TIME,
  q.TOTAL_HITS,
  q.NUM_CANDIDATES,
  q.QUERY_JSON,
  q.SPAN_ID,
  q.TRACE_ID
FROM ANALYTICS.KINESIS.ELASTICSEARCH_QUERIES q
JOIN percentiles p ON q.QUERY_NAME = p.QUERY_NAME
WHERE q.RETRIEVAL_PURPOSE  = '{RETRIEVAL_PURPOSE}'
  AND q.QUERY_NAME         IN ({QUERY_NAMES_LIST})
  AND q.RETRIEVAL_STRATEGY = '{RETRIEVAL_STRATEGY}'
  AND q.RETRIEVAL_TARGET   = '{RETRIEVAL_TARGET}'
  AND q.CREATED_AT         >= DATEADD(hour, -1, CURRENT_TIMESTAMP())
  AND q.QUERY_RUNNING_TIME <= p.p50_ms
  AND NOT q.IS_TIMED_OUT
ORDER BY RANDOM()
LIMIT 10;
```

### 3c. Extract and compare query shapes

Before performing the clause-by-clause diff, compute a **query shape** for every sample
returned by 3a and 3b using the value-stripping rules defined in the Query Shape Concept
section above.

**Shape extraction procedure (apply to each QUERY_JSON sample):**

1. Walk the JSON tree recursively.
2. Replace every leaf value that is a filter condition with the appropriate placeholder
   (`__value__`, `__values__`, `__vector__`, `__num__`). Preserve structural keys and
   parameter values (e.g., `k`, `size`, `track_total_hits`).
3. Serialize the result as compact JSON. This is the shape for that execution.

**Shape grouping:**

- Group the slow samples (Phase 3a) and fast samples (Phase 3b) by their computed shape.
- For each `{ RETRIEVAL_PURPOSE, RETRIEVAL_TARGET, RETRIEVAL_STRATEGY, QUERY_NAME }` tuple
  there should be a **finite, small set of distinct shapes** — ideally one, two at most —
  because each distinct shape corresponds to a different code path in the query builder.
- Report the shape(s) found and how many samples (slow / fast) fall into each shape bucket.

**Interpretation:**

| Observation                                     | Conclusion                                                                                    |
| ----------------------------------------------- | --------------------------------------------------------------------------------------------- |
| Slow and fast samples have **different shapes** | The structural difference is the latency driver — focus there                                 |
| Slow and fast samples have **the same shape**   | Data skew / filter cardinality is the driver — focus on which values expand the document set  |
| Multiple shapes exist for one tuple             | Conditional query branches exist; measure p95 per shape to identify which branch is expensive |

**Concrete example:** Given this filter in a slow sample:

```json
{
  "terms": {
    "taxonomyTypeToken": [
      "tt_2d79auvsp2",
      "tt_5fj6cswvrp",
      "tt_7kw2xmb4kd",
      "tt_8ef593zdk5",
      "tt_bww2wvgg3h",
      "tt_ecuxw6acpv",
      "tt_fkcwq9nge2",
      "tt_fmt3bzxz3c",
      "tt_fxr5dqef9q",
      "tt_gdarpawjhg",
      "tt_sz6eu3pnbs",
      "tt_tb6r7uz7vp",
      "tt_uhg9zjnbba",
      "tt_wgqnzma733",
      "tt_yc27ts7g4c",
      "tt_yxbme3q2kh",
      "tt_zzpr5ezyg3"
    ]
  }
}
```

The shape is:

```json
{
  "terms": {
    "taxonomyTypeToken": [
      "__values__"
    ]
  }
}
```

The shape is identical whether 1 or 17 tokens appear in the `terms` list. This lets you
determine whether query structure is shared across all executions, and then look at
_how many_ tokens are in the list as a cardinality signal (see Filter Pattern Analysis).

### 3d. Analyze the QUERY_JSON diff

After establishing shapes, compare slow vs fast samples side-by-side within the same shape
bucket. Look for structural differences, not just filter values. The goal is to find
**which query clauses or filter patterns correlate with high latency**:

| Area to inspect        | What to look for                                                                                                                                                                                                                                                                                                                                                                  |
| ---------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Filter cardinality** | Are slow queries using `terms` filters with large arrays? Large IN-lists reduce Lucene cache efficiency.                                                                                                                                                                                                                                                                          |
| **`from` / `size`**    | Is `size` set to a very large number (e.g. > 100)? Deep pagination (`from` > 1000) is expensive.                                                                                                                                                                                                                                                                                  |
| **`track_total_hits`** | Set to `true` or a large number? Counting all matching docs forces a full scan. Use `false` or cap it.                                                                                                                                                                                                                                                                            |
| **KNN / ANN params**   | Is `num_candidates` equal to `k`? This is a critical red flag for filtered KNN. When `num_candidates = k`, ES has zero buffer to reject filtered-out candidates; in sparse-category or heavily-filtered queries this causes timeouts. The fix is to increase `num_candidates` to 2-4× `k`. Conversely, `num_candidates` much larger than `k` without filters wastes scoring work. |
| **Aggregations**       | Do slow queries include expensive `aggs` (e.g. `terms` on high-cardinality fields)?                                                                                                                                                                                                                                                                                               |
| **`_source` fields**   | Are slow queries fetching all fields (`"_source": true`) or many stored fields? Prefer field selection.                                                                                                                                                                                                                                                                           |
| **Query complexity**   | Are slow queries using deeply nested `bool` / `function_score` clauses?                                                                                                                                                                                                                                                                                                           |
| **Script scores**      | Are slow queries using `script_score`? Scripts execute per-document and are expensive.                                                                                                                                                                                                                                                                                            |
| **Wildcard / regex**   | Are there `wildcard`, `prefix`, or `regexp` clauses? These bypass the inverted index.                                                                                                                                                                                                                                                                                             |
| **Sort clauses**       | Are slow queries sorting on non-indexed or script-based fields?                                                                                                                                                                                                                                                                                                                   |

Note any filter values that appear frequently in slow queries but rarely in fast ones —
these may indicate data skew (certain filter values matching far more documents).

### 3e. Cross-reference with SPAN_ID

If any slow queries from Phase 3a have a non-null `SPAN_ID`, try fetching their
Datadog traces: read and follow [analyze-trace](../analyze-trace/SKILL.md) with the corresponding `TRACE_ID`.
This provides full stack context for the worst queries.

Note: Datadog samples spans, so not every SPAN_ID will exist. Try a few from the
slowest queries before giving up.

---

## Phase 4: Root Cause Synthesis

After collecting data from Phases 1–3, synthesize the findings into root causes.
Group findings by the type of optimization required:

### Query-Level Optimizations

Issues that can be fixed by changing the query structure sent to Elasticsearch:

- **Oversized result sets**: `size` too large, `track_total_hits: true` unnecessarily
- **Missing filter push-down**: filters that should pre-select fewer documents
- **`num_candidates = k` with filters**: if the query uses a `knn.filter` and `num_candidates` equals `k`, increase `num_candidates` to 2-4× `k`. The buffer lets ES reject filtered-out HNSW candidates without timing out. If `num_candidates` is already much larger than `k` without filters, reducing it is safe.
- **Expensive aggregations**: moving aggregations to a separate, infrequent query
- **Field selection**: fetching only needed `_source` fields
- **Script score removal**: replacing with indexed numeric fields where possible

### Filter Pattern Optimizations

Issues tied to specific filter values or patterns that expand the document set.
**Before diving into filter values, confirm via shape analysis that slow and fast
queries share the same shape** — if they differ structurally, this section is secondary.

- **Cardinality outliers**: certain filter values match far more documents than others,
  creating a long-tail in the running time distribution. These often explain the gap
  between p50 and p95. For `terms` filters (e.g. `taxonomyTypeToken`), large arrays
  reduce Lucene cache efficiency — note the array length distribution across slow vs fast.
- **Shape-correlated latency**: if multiple shapes exist for a tuple, compute p95 per
  shape bucket to determine which execution branch is expensive. Report which shape
  accounts for the majority of slow queries.
- **Missing pre-filtering**: adding a cheaper term filter before an expensive kNN stage
- **Caching opportunities**: frequently repeated filters are candidates for
  Elasticsearch query caching or application-layer caching

### Infrastructure Optimizations

Issues that require index or cluster-level changes (flag but don't prescribe in detail —
these need review by the search infrastructure team):

- Shard imbalance (certain shards consistently slower)
- Index mapping issues (dynamic mappings, keyword fields used for range queries)
- Segment count (unmerged segments slow queries)

---

## Phase 5: Output Report

Produce a structured markdown report with the following sections.

### Report Template

```markdown
# Elasticsearch Query Analysis: {RETRIEVAL_PURPOSE} / {QUERY_NAMES}

**Analysis window**: last 1 hour  
**Analyzed**: {timestamp}

---

## 1. Baseline Performance

| QUERY_NAME | Queries | Timeout % | p50 | p75 | p90 | p95 | p99 |
| ---------- | ------- | --------- | --- | --- | --- | --- | --- |
| ...        | ...     | ...       | ... | ... | ... | ... | ... |

**Fan-out**: {avg / p95 fan-out per QUERY_NAME — note if > 1}

**Trend**: {stable / increasing / decreased since DATE}

**Datadog p95**: {value from Datadog, or "unavailable"}

---

## 2. Key Findings

### Finding 1: {concise title}

**Impact**: estimated X ms reduction in p95 if fixed  
**Evidence**: {specific queries / JSON diffs / correlations that support this}  
**Recommendation**: {concrete, actionable change}

### Finding 2: ...

_(rank findings by estimated p95 impact, highest first)_

---

## 3. Query Shape Analysis

**Distinct shapes found for this tuple:**

| Shape ID | Shape (value-stripped JSON)                            | Slow samples | Fast samples |
| -------- | ------------------------------------------------------ | ------------ | ------------ |
| S1       | `{"bool":{"filter":[{"term":{"field":"__value__"}}]}}` | N            | M            |
| ...      | ...                                                    | ...          | ...          |

_(Use compact JSON from Phase 3c; show one row per distinct shape. If only one shape was found, still include the table with a single row.)_

**Shape interpretation:**

- If all samples share one shape → latency differences are value/cardinality-driven (see §5)
- If slow samples cluster in a different shape than fast samples → the structural difference
  is the primary latency driver (see §4 for the specific clause)

---

## 4. Query Structure Differences (Slow vs Fast)

{Side-by-side summary of the structural differences found in Phase 3d, scoped to
the same shape bucket where possible}

Example slow query JSON excerpt:
\`\`\`json
{ ... }
\`\`\`

Example fast query JSON excerpt:
\`\`\`json
{ ... }
\`\`\`

---

## 5. Filter Pattern Analysis

{Which filter values or combinations appear most frequently in slow queries.
Include counts / percentages where available. Note array lengths for `terms` filters —
large arrays expand the Lucene bitset and reduce cache hit rates.}

---

## 6. Recommended Next Steps

Ordered by estimated impact:

1. **[Highest impact]** {description and how to implement}
2. ...
3. ...

**Infrastructure items** (requires search infra team review):

- ...

---

## 7. Sample Traces for Deep Dive

{List of TRACE_ID values from the slowest query samples for manual inspection
in Datadog APM — include the QUERY_RUNNING_TIME and QUERY_NAME for each}
```

### Guidelines for the report

- Be specific: name the exact JSON field that is the problem, not just "the query is expensive"
- Quantify wherever possible: "removing `track_total_hits: true` eliminates full-index counting,
  which accounts for ~30% of slow-query execution time based on TOTAL_HITS correlation of 0.45"
- Distinguish between changes the calling service can make (query structure) vs changes
  that require index/cluster work
- Do not fabricate numbers — if Datadog data is unavailable, say so
- Always compute query shapes (Phase 3c) before drawing structural conclusions — report how
  many distinct shapes exist for the tuple and which shape bucket the slow queries fall into
- If the slow and fast queries share the same query shape (only filter values differ), say so
  explicitly and focus on data-skew / filter-cardinality explanations (e.g. `terms` array length)

---

## Important Rules

- **Never fabricate query data** — only analyze what Snowflake and Datadog return
- **Run Snowflake queries sequentially** — the MCP proxy does not support concurrent
  connections; send one query per turn to avoid 502 errors
- **Check for null QUERY_JSON** before analysis — some rows may have null or empty JSON;
  skip these and note the count
- **QUERY_ID is the unit of analysis**, not REQUEST_ID — a single request can generate
  multiple QUERY_IDs for the same QUERY_NAME, all of which contribute independently to p95
- **Fan-out matters for p95 at the request level**: if a request fires N queries in parallel,
  the request latency is bounded by the slowest query. High fan-out magnifies the tail.
- **Filter value vs filter structure**: always distinguish between "the query structure is
  expensive" (fixable by changing the query template) and "certain filter values produce
  expensive executions" (may require data-side solutions or query routing)
- **Limit QUERY_JSON samples**: fetch at most 15 slow and 10 fast samples to avoid
  overwhelming the context window; the goal is structural patterns, not exhaustive review
