create table if not exists {{ params.table }} (
      table_name varchar comment 'SQL table the entity belongs to'
    , entity_id varchar comment 'Primary key to heal on MySQL: signed MySQL id, or token for token-PK tables'
)
comment = 'Current stale-MySQL primary keys (stale_db = source: missing on MySQL, or lesser MySQL VERSION). Published as shipping-source-drift-*.csv for Backfila (CRDB to MySQL)'
;
