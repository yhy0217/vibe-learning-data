/*
    Current-run stale-CRDB primary keys for one mismatch-DAG table.

    Used by the backfill mismatch DAG (the only CSV publisher). Source: this run's
    rows in etl.backfill_{env}_shipping_data_mismatches. `ds` is the CSV filename
    stamp from set_export_timestamp (UTC yyyyMMddHHmmss, as TIMESTAMP_NTZ) — the
    same value insert_mismatch_data writes. Prior runs are ignored, so a healed
    id absent from this ds is not published. Same-interval reruns get a new
    stamp and a new object key; files are not overwritten across runs.

    Keep stale_db = 'target'. SOURCE_VERSION and UPDATED_AT are not clocks.
    fulfillment_credentials payload diffs are dropped when this file is rendered
    for that table; missing-on-target credential rows still export.

    Schema, audit table, and table_name are substituted when the DAG is parsed.
    They are not Airflow task params: production has dag_run_conf_overrides_params on.
    The ds predicate stays an Airflow template so it matches the filename stamp.
    The stamp is produced by export_timestamp (14 digits); filename_ts_to_ds
    converts it to ISO before the quoted TIMESTAMP_NTZ literal.
*/

select
      table_name
    , identifier as entity_id
from __MISMATCH_SCHEMA__.__MISMATCH_TABLE__
where ds = '__DS_EXPR__'::timestamp_ntz
  and table_name = '__TABLE_NAME__'
  and identifier is not null
  and trim(identifier) != ''
  and stale_db = 'target'
  and not (__MISSING_ONLY_PREDICATE__)
group by 1, 2
