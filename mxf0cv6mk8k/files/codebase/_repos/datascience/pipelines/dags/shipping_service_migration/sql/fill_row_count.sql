-- Count mismatch rows for this run's ds. Scheduled DAGs use the window
-- start. Weekly backfill uses the CSV filename stamp from
-- set_export_timestamp (converted with filename_ts_to_ds). The ds
-- expression is baked at DAG parse.
select
    '__TABLE_NAME__' as table_name
    , count(1) as row_count
    , '__DS_EXPR__'::timestamp_ntz as ds
from
    __SCHEMA_NAME__.__DATA_MISMATCH_TABLE__
where
    ds = '__DS_EXPR__'::timestamp_ntz
    and table_name = '__TABLE_NAME__'
;
