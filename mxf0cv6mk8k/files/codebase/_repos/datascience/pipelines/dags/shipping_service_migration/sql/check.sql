-- Zero-tolerance check: alert if this run found any mismatches.
-- See references/alerting-strategies.md for lag tuning and escalation guidance.
--
-- Scheduled DAGs use the window start. Weekly backfill uses the CSV
-- filename stamp from set_export_timestamp (converted with
-- filename_ts_to_ds). The ds expression is baked at DAG parse.
with
num_of_mismatches_current_run as (
    select
        coalesce(sum(row_count), 0) as current_run_sum
    from __SCHEMA_NAME__.__ROW_COUNTS_TABLE__
    where
        ds = '__DS_EXPR__'::timestamp_ntz
        and table_name = '__TABLE_NAME__'
)

select
    concat('Mismatched rows: ', current_run_sum) as failure_trend
    , current_run_sum = 0 as is_row_count_within_tolerance_percentage
from num_of_mismatches_current_run
;
