-- =====================================================================
-- Snowflake Cost Review: query set
-- Run in order. Set :DAYS (default 21) consistently across all queries.
-- Every query is read-only.
--
-- TIMEOUT WARNING, read before you start:
--   Queries against ACCOUNT_USAGE.QUERY_HISTORY and TABLE_STORAGE_METRICS
--   frequently exceed 180s on an X-Small reporting warehouse. Where a query
--   below carries a "FALLBACK" note, use the shorter window rather than
--   retrying the long one, and label the resulting tab with the window used.
-- =====================================================================


-- ---------------------------------------------------------------------
-- 0. Environment check. Always run first.
-- ---------------------------------------------------------------------
SELECT CURRENT_ACCOUNT(), CURRENT_REGION(), CURRENT_ROLE(),
       CURRENT_WAREHOUSE(), CURRENT_DATE();


-- ---------------------------------------------------------------------
-- 1. FULL BILL by service type. The authoritative dollar source.
--    Everything else in the workbook reconciles to this.
-- ---------------------------------------------------------------------
SELECT service_type,
       SUM(usage_in_currency) AS cost,
       SUM(usage)             AS usage_qty,
       ANY_VALUE(currency)    AS currency
FROM snowflake.organization_usage.usage_in_currency_daily
WHERE usage_date >= DATEADD(day, -21, CURRENT_DATE())
  AND usage_date <  CURRENT_DATE()
GROUP BY service_type
ORDER BY cost DESC;


-- ---------------------------------------------------------------------
-- 2. DAILY SPEND. Feeds the trend chart. Must sum to query 1's total.
-- ---------------------------------------------------------------------
SELECT usage_date, ROUND(SUM(usage_in_currency), 0) AS cost
FROM snowflake.organization_usage.usage_in_currency_daily
WHERE usage_date >= DATEADD(day, -21, CURRENT_DATE())
  AND usage_date <  CURRENT_DATE()
GROUP BY usage_date
ORDER BY usage_date;

-- Derive the unit rates from queries 1 and 2, do not hardcode them:
--   credit rate  = WAREHOUSE_METERING cost / WAREHOUSE_METERING usage
--   storage rate = STORAGE cost / STORAGE usage   (usage is in TB-months)


-- ---------------------------------------------------------------------
-- 3. COST BY WAREHOUSE, including idle.
--    idle = metered compute - compute attributable to a query.
--    Use credits_used_compute for cost, NOT credits_used.
-- ---------------------------------------------------------------------
WITH metering AS (
  SELECT warehouse_name,
         SUM(credits_used)                AS credits_total,
         SUM(credits_used_compute)        AS credits_compute,
         SUM(credits_used_cloud_services) AS credits_cloud_services
  FROM snowflake.account_usage.warehouse_metering_history
  WHERE start_time >= DATEADD(day, -21, CURRENT_TIMESTAMP())
  GROUP BY warehouse_name
),
attributed AS (
  SELECT warehouse_name,
         SUM(credits_attributed_compute)      AS credits_attributed,
         SUM(credits_used_query_acceleration) AS credits_qas
  FROM snowflake.account_usage.query_attribution_history
  WHERE start_time >= DATEADD(day, -21, CURRENT_TIMESTAMP())
  GROUP BY warehouse_name
)
SELECT m.warehouse_name,
       m.credits_total,
       m.credits_compute,
       m.credits_cloud_services,
       COALESCE(a.credits_attributed, 0) AS credits_attributed,
       COALESCE(a.credits_qas, 0)        AS credits_qas,
       GREATEST(m.credits_compute - COALESCE(a.credits_attributed, 0), 0) AS idle_credits,
       ROUND(GREATEST(m.credits_compute - COALESCE(a.credits_attributed, 0), 0)
             / NULLIF(m.credits_compute, 0) * 100, 1) AS idle_pct
FROM metering m
LEFT JOIN attributed a ON a.warehouse_name = m.warehouse_name
ORDER BY m.credits_total DESC;


-- ---------------------------------------------------------------------
-- 4. WAREHOUSE CONFIGURATION. Size, clusters, auto-suspend.
--    SHOW output cannot be filtered with LIKE; read the columns you need.
-- ---------------------------------------------------------------------
SHOW WAREHOUSES;

-- Statement timeout, one warehouse at a time. Requires USAGE on the warehouse.
-- If the role lacks USAGE, mark the value "(est)" in the workbook rather than guessing.
SHOW PARAMETERS LIKE 'STATEMENT_TIMEOUT_IN_SECONDS' IN WAREHOUSE <NAME>;


-- ---------------------------------------------------------------------
-- 5. WORKLOAD AND OWNER COUNTS per warehouse.
-- ---------------------------------------------------------------------
SELECT warehouse_name,
       COUNT(DISTINCT COALESCE(TRY_PARSE_JSON(query_tag):dag::string, '<untagged>')) AS distinct_workloads,
       COUNT(DISTINCT COALESCE(TRY_PARSE_JSON(query_tag):owner::string, user_name))  AS distinct_owners
FROM snowflake.account_usage.query_attribution_history
WHERE start_time >= DATEADD(day, -21, CURRENT_TIMESTAMP())
GROUP BY warehouse_name
ORDER BY distinct_workloads DESC;


-- ---------------------------------------------------------------------
-- 6. ATTRIBUTION COVERAGE. Run this before trusting any owner or DAG split.
--    Tells you what share of credits carries no tag at all.
-- ---------------------------------------------------------------------
SELECT COUNT(*)                            AS total_rows,
       SUM(credits_attributed_compute)     AS total_credits,
       COUNT_IF(query_tag IS NULL OR query_tag = '') AS untagged_rows,
       SUM(CASE WHEN query_tag IS NULL OR query_tag = ''
                THEN credits_attributed_compute ELSE 0 END) AS untagged_credits
FROM snowflake.account_usage.query_attribution_history
WHERE start_time >= DATEADD(day, -21, CURRENT_TIMESTAMP());


-- ---------------------------------------------------------------------
-- 7. COST BY OWNER.
--    Faire's Airflow query_tag is JSON with owner / dag / pod / department.
--    Some tags are plain strings (query_runner, fivetran_dbt). Handle both.
-- ---------------------------------------------------------------------
WITH parsed AS (
  SELECT user_name,
         credits_attributed_compute AS credits,
         TRY_PARSE_JSON(query_tag)  AS tag_json,
         query_tag
  FROM snowflake.account_usage.query_attribution_history
  WHERE start_time >= DATEADD(day, -21, CURRENT_TIMESTAMP())
),
owned AS (
  SELECT COALESCE(tag_json:owner::string,
                  CASE WHEN tag_json IS NULL AND query_tag <> '' THEN query_tag END,
                  user_name) AS owner,
         COALESCE(tag_json:dag::string,
                  CASE WHEN tag_json IS NULL AND query_tag <> '' THEN query_tag END,
                  '<no-dag-tag>') AS dag,
         credits
  FROM parsed
)
SELECT owner,
       SUM(credits)            AS credits,
       COUNT(*)                AS queries,
       COUNT(DISTINCT dag)     AS dags
FROM owned
GROUP BY owner
ORDER BY credits DESC
LIMIT 40;

-- After running this, scan the owner list for the same person appearing twice
-- under '@name' and 'name'. At Faire this is common and it halves people's
-- apparent spend. Flag duplicates in the workbook; do not silently merge them.


-- ---------------------------------------------------------------------
-- 8. COST BY WORKLOAD (Airflow DAG).
-- ---------------------------------------------------------------------
WITH parsed AS (
  SELECT user_name, warehouse_name,
         credits_attributed_compute AS credits,
         TRY_PARSE_JSON(query_tag)  AS tag_json,
         query_tag
  FROM snowflake.account_usage.query_attribution_history
  WHERE start_time >= DATEADD(day, -21, CURRENT_TIMESTAMP())
)
SELECT COALESCE(tag_json:dag::string,
                CASE WHEN tag_json IS NULL AND query_tag <> '' THEN query_tag END,
                '<no-dag-tag>') AS dag,
       COALESCE(tag_json:owner::string, user_name) AS owner,
       ANY_VALUE(warehouse_name) AS primary_warehouse,
       SUM(credits)              AS credits,
       COUNT(*)                  AS queries
FROM parsed
GROUP BY 1, 2
ORDER BY credits DESC
LIMIT 40;

-- Compute credits-per-1000-queries in the workbook. It is the column that
-- separates "expensive query shape" from "lots of cheap queries", which are
-- entirely different problems with different fixes.


-- ---------------------------------------------------------------------
-- 9. MOST EXPENSIVE QUERY PATTERNS.
--    Grouped by parameterized hash so one fix covers every execution.
-- ---------------------------------------------------------------------
SELECT query_parameterized_hash AS hash,
       ANY_VALUE(user_name)     AS user_name,
       ANY_VALUE(TRY_PARSE_JSON(query_tag):owner::string) AS owner_tag,
       ANY_VALUE(TRY_PARSE_JSON(query_tag):dag::string)   AS dag_tag,
       ANY_VALUE(warehouse_name) AS warehouse_name,
       COUNT(*)                  AS runs,
       SUM(credits_attributed_compute) AS credits
FROM snowflake.account_usage.query_attribution_history
WHERE start_time >= DATEADD(day, -21, CURRENT_TIMESTAMP())
  AND query_parameterized_hash IS NOT NULL
GROUP BY hash
ORDER BY credits DESC
LIMIT 30;


-- ---------------------------------------------------------------------
-- 10. STORAGE by database.
--     Use DATABASE_STORAGE_USAGE_HISTORY. TABLE_STORAGE_METRICS times out
--     on a small warehouse and is not worth the retries.
-- ---------------------------------------------------------------------
SELECT database_name,
       average_database_bytes / POWER(1024, 4) AS active_tb,
       average_failsafe_bytes / POWER(1024, 4) AS failsafe_tb
FROM snowflake.account_usage.database_storage_usage_history
WHERE usage_date = (SELECT MAX(usage_date)
                    FROM snowflake.account_usage.database_storage_usage_history)
  AND deleted IS NULL
ORDER BY active_tb DESC
LIMIT 20;

-- A fail-safe to active ratio above ~15% means high churn on permanent tables:
-- a candidate for conversion to transient. Below ~5% there is no easy win and
-- the lever is retention, not table type.


-- ---------------------------------------------------------------------
-- 11. DISK SPILL by warehouse.
--     FALLBACK: 21 days will not complete. Use 3 days. Ratios are stable
--     across the sample even though absolute volumes are not.
-- ---------------------------------------------------------------------
SELECT warehouse_name,
       SUM(bytes_scanned)                     / POWER(1024, 4) AS scanned_tb,
       SUM(bytes_spilled_to_local_storage)    / POWER(1024, 4) AS local_spill_tb,
       SUM(bytes_spilled_to_remote_storage)   / POWER(1024, 4) AS remote_spill_tb
FROM snowflake.account_usage.query_history
WHERE start_time >= DATEADD(day, -3, CURRENT_TIMESTAMP())
  AND warehouse_name IN (<top 8-10 warehouses from query 3>)
GROUP BY warehouse_name
ORDER BY local_spill_tb DESC;


-- ---------------------------------------------------------------------
-- 12. DISK SPILL by workload. This is the one that names the culprit.
--     FALLBACK: 3 days.
-- ---------------------------------------------------------------------
SELECT COALESCE(TRY_PARSE_JSON(query_tag):dag::string, '<untagged>') AS dag,
       COALESCE(TRY_PARSE_JSON(query_tag):owner::string, user_name)  AS owner,
       ANY_VALUE(warehouse_name) AS wh,
       SUM(bytes_spilled_to_local_storage) / POWER(1024, 4) AS local_spill_tb,
       SUM(bytes_scanned)                  / POWER(1024, 4) AS scanned_tb,
       COUNT(*) AS queries
FROM snowflake.account_usage.query_history
WHERE start_time >= DATEADD(day, -3, CURRENT_TIMESTAMP())
  AND bytes_spilled_to_local_storage > 0
GROUP BY 1, 2
ORDER BY local_spill_tb DESC
LIMIT 15;

-- spill:scan above 1.0x means the query writes more overflow than it reads.
-- That is a query-shape problem (usually wide columns carried through a join
-- before they are needed), not a warehouse-size problem. Sizing up hides it
-- and costs more.


-- ---------------------------------------------------------------------
-- 13. RELIABILITY. Failure rate, timeouts, long runners.
--     FALLBACK: 7 days.
--     error_code 000630 = statement hit STATEMENT_TIMEOUT_IN_SECONDS.
-- ---------------------------------------------------------------------
SELECT warehouse_name,
       COUNT(*)                                AS total_queries,
       COUNT_IF(execution_status = 'FAIL')     AS failed,
       COUNT_IF(error_code = '000630')         AS timed_out,
       ROUND(MAX(total_elapsed_time) / 3600000.0, 2) AS longest_hrs,
       COUNT_IF(total_elapsed_time >  3600000) AS over_1h,
       COUNT_IF(total_elapsed_time > 14400000) AS over_4h
FROM snowflake.account_usage.query_history
WHERE start_time >= DATEADD(day, -7, CURRENT_TIMESTAMP())
  AND warehouse_name IN (<top 8-10 warehouses from query 3>)
GROUP BY warehouse_name
ORDER BY total_queries DESC;

-- Always compare `failed` against `timed_out`. If failures vastly exceed
-- timeouts, the problem is not statement timeouts and timeout tuning will not
-- touch it. Say so explicitly rather than recommending a timeout change.


-- ---------------------------------------------------------------------
-- 14. WEEK-OVER-WEEK GROWTH, warehouses.
--     Three 7-day buckets across the window. wk=2 oldest, wk=0 latest.
-- ---------------------------------------------------------------------
WITH d AS (
  SELECT warehouse_name,
         FLOOR(DATEDIFF('day', start_time, CURRENT_TIMESTAMP()) / 7) AS wk,
         SUM(credits_used) AS credits
  FROM snowflake.account_usage.warehouse_metering_history
  WHERE start_time >= DATEADD(day, -21, CURRENT_TIMESTAMP())
  GROUP BY 1, 2
)
SELECT warehouse_name,
       MAX(CASE WHEN wk = 2 THEN credits END) AS wk1_oldest,
       MAX(CASE WHEN wk = 1 THEN credits END) AS wk2_mid,
       MAX(CASE WHEN wk = 0 THEN credits END) AS wk3_latest,
       ROUND((MAX(CASE WHEN wk = 1 THEN credits END)
              / NULLIF(MAX(CASE WHEN wk = 2 THEN credits END), 0) - 1) * 100, 1) AS growth_w2_pct,
       ROUND((MAX(CASE WHEN wk = 0 THEN credits END)
              / NULLIF(MAX(CASE WHEN wk = 1 THEN credits END), 0) - 1) * 100, 1) AS growth_w3_pct
FROM d
GROUP BY warehouse_name
HAVING SUM(credits) > 100
ORDER BY SUM(credits) DESC;


-- ---------------------------------------------------------------------
-- 15. WEEK-OVER-WEEK GROWTH, owners. Same shape, keyed on owner.
-- ---------------------------------------------------------------------
WITH d AS (
  SELECT COALESCE(TRY_PARSE_JSON(query_tag):owner::string, user_name) AS owner,
         FLOOR(DATEDIFF('day', start_time, CURRENT_TIMESTAMP()) / 7) AS wk,
         SUM(credits_attributed_compute) AS credits
  FROM snowflake.account_usage.query_attribution_history
  WHERE start_time >= DATEADD(day, -21, CURRENT_TIMESTAMP())
  GROUP BY 1, 2
)
SELECT owner,
       ROUND(MAX(CASE WHEN wk = 2 THEN credits END), 0) AS wk1_oldest,
       ROUND(MAX(CASE WHEN wk = 1 THEN credits END), 0) AS wk2_mid,
       ROUND(MAX(CASE WHEN wk = 0 THEN credits END), 0) AS wk3_latest,
       ROUND(SUM(credits), 0) AS total_credits
FROM d
GROUP BY owner
HAVING SUM(credits) > 300
ORDER BY total_credits DESC;


-- ---------------------------------------------------------------------
-- 16. GROWTH DRILL-DOWN. Run only for an owner or warehouse that trips the
--     sustained-growth test in analysis-rules.md. Establishes whether the
--     growth is a backfill (self-limiting) or steady-state (not).
-- ---------------------------------------------------------------------
SELECT TRY_PARSE_JSON(query_tag):dag::string AS dag,
       ANY_VALUE(warehouse_name) AS wh,
       ROUND(SUM(CASE WHEN start_time <  DATEADD(day, -14, CURRENT_TIMESTAMP())
                      THEN credits_attributed_compute END), 0) AS wk1,
       ROUND(SUM(CASE WHEN start_time >= DATEADD(day, -14, CURRENT_TIMESTAMP())
                       AND start_time <  DATEADD(day,  -7, CURRENT_TIMESTAMP())
                      THEN credits_attributed_compute END), 0) AS wk2,
       ROUND(SUM(CASE WHEN start_time >= DATEADD(day, -7, CURRENT_TIMESTAMP())
                      THEN credits_attributed_compute END), 0) AS wk3,
       ROUND(SUM(credits_attributed_compute), 0) AS total
FROM snowflake.account_usage.query_attribution_history
WHERE start_time >= DATEADD(day, -21, CURRENT_TIMESTAMP())
  AND TRY_PARSE_JSON(query_tag):owner::string IN ('<owner>')
GROUP BY dag
ORDER BY total DESC
LIMIT 12;


-- ---------------------------------------------------------------------
-- 17. WAREHOUSE CAP SENSITIVITY: workload tier mix per warehouse.
--
--     READ THIS FIRST: Faire has NO formal P0/P1/P2 register for pipelines.
--     Verified against airflow/include/config/default_args.py (owner/pillar/pod
--     only), airflow/ci_tests/ownership/ (attribution only) and Notion, where a
--     unified criticality definition is still an open action item. The CASE
--     below ASSIGNS tiers from naming convention. Label the output as assigned,
--     never as looked up. Re-verify that no register has appeared before reusing.
--
--     The real machine-readable signal that does exist:
--     airflow/dags/sla_monitoring/config.py, declared SLAs for ~120 DAGs.
-- ---------------------------------------------------------------------
WITH d AS (
  SELECT warehouse_name AS wh,
         COALESCE(TRY_PARSE_JSON(query_tag):dag::string,
                  '<untagged:' || user_name || '>') AS dag,
         SUM(credits_attributed_compute) AS cr
  FROM snowflake.account_usage.query_attribution_history
  WHERE start_time >= DATEADD(day, -21, CURRENT_TIMESTAMP())
    AND warehouse_name IN (<top 10 warehouses from query 3>)
  GROUP BY 1, 2
),
t AS (
  SELECT wh, dag, cr,
    CASE
      -- non-production by construction
      WHEN LOWER(dag) LIKE '%backfill%' OR LOWER(dag) LIKE '%benchmark%' OR dag = 'ad-hoc'
        OR LOWER(dag) LIKE '%scratch%' OR LOWER(dag) LIKE '%sandbox%'
        OR REGEXP_LIKE(LOWER(dag), '.*_(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)_[0-9]{4}$')
        OR REGEXP_LIKE(LOWER(dag), '.*_v1_1_.*')
        OR dag LIKE '<untagged:SERV_MODE%'
        OR REGEXP_LIKE(dag, '^<untagged:[A-Z]+\\.[A-Z]+>$')
      THEN 'P2'
      -- canonical layer, offline feature serving, live bidding signals
      WHEN STARTSWITH(LOWER(dag), 'canonical_') OR STARTSWITH(LOWER(dag), 'prv_discovery_')
        OR REGEXP_LIKE(LOWER(dag), '.*offline_feature_generator.*')
        OR REGEXP_LIKE(LOWER(dag), '.*compute_offline_features$')
        OR REGEXP_LIKE(LOWER(dag), '.*retailer_ltv_low_latency.*')
      THEN 'P0'
      ELSE 'P1'
    END AS tier
  FROM d
)
SELECT wh,
       COUNT_IF(tier = 'P0') AS n_p0,
       COUNT_IF(tier = 'P1') AS n_p1,
       COUNT_IF(tier = 'P2') AS n_p2,
       COUNT(*)               AS n_workloads,
       ROUND(COALESCE(SUM(CASE WHEN tier IN ('P0','P1') THEN cr END), 0), 0) AS critical_credits,
       ROUND(COALESCE(SUM(CASE WHEN tier = 'P2' THEN cr END), 0), 0)         AS p2_credits,
       ROUND(SUM(cr), 0) AS total_credits
FROM t GROUP BY wh ORDER BY total_credits DESC;

-- Non-production share = p2_credits / total_credits. This is the cap-headroom
-- signal: how much of the warehouse a ceiling can bite into before it reaches
-- production work. A warehouse at 0% has nowhere safe for a quota to land.
-- Cross-check the top 12 workloads per warehouse by eye before publishing:
--   QUALIFY ROW_NUMBER() OVER (PARTITION BY wh ORDER BY cr DESC) <= 12
-- Naming conventions lie often enough that a manual pass is worth the minute.


-- ---------------------------------------------------------------------
-- 18. STORAGE STATE CHECK. Run before writing any storage recommendation.
--     A falling fail-safe number does NOT mean a transient conversion
--     happened. Verify is_transient directly. TABLES is far faster than
--     TABLE_STORAGE_METRICS, which times out on a small warehouse.
-- ---------------------------------------------------------------------
SELECT table_catalog || '.' || table_schema AS schema_name,
       is_transient,
       COUNT(*) AS n_tables,
       ROUND(SUM(bytes) / POWER(1024, 4), 1) AS active_tb
FROM snowflake.account_usage.tables
WHERE table_catalog = '<DB>' AND deleted IS NULL AND bytes > 0
GROUP BY 1, 2
ORDER BY active_tb DESC
LIMIT 15;


-- ---------------------------------------------------------------------
-- 19. STORAGE TREND. Always run alongside query 18.
--     Fail-safe is a 7-day trailing copy of churned data, so a database in
--     the middle of a deletion campaign shows an inflated fail-safe while it
--     runs and an artificially low one for about a week after it stops.
--     A single day's reading will mislead you. Look at the shape.
-- ---------------------------------------------------------------------
SELECT usage_date,
       ROUND(average_database_bytes / POWER(1024, 4), 1) AS active_tb,
       ROUND(average_failsafe_bytes / POWER(1024, 4), 1) AS failsafe_tb
FROM snowflake.account_usage.database_storage_usage_history
WHERE database_name = '<DB>'
  AND usage_date >= DATEADD(day, -120, CURRENT_DATE())
ORDER BY usage_date;
