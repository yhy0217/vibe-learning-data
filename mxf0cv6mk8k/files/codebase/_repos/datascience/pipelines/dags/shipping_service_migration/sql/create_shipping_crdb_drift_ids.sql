create table if not exists {{ params.table }} (
      table_name varchar comment 'SQL table the entity belongs to'
    , entity_id varchar comment 'Primary key to hole-fill: signed MySQL id, or token for token-PK tables'
)
comment = 'Current stale-CRDB primary keys (stale_db = target: missing on CRDB, or lesser CRDB VERSION). Either fill UNION arm can produce an exportable row; published as shipping-target-drift-*.csv for Backfila'
;
