CREATE TABLE IF NOT EXISTS {{ params.table }}
  (
     table_name   VARCHAR comment 'The name of the DB table where the mismatched data is on',
     identifier   VARCHAR comment 'The identifier of the row',
     source_row   OBJECT comment 'The row in the source (monolith) DB',
     service_row  OBJECT comment 'The row in the target (migrated service) DB',
     stale_db    VARCHAR comment 'Which replica is stale: target (missing on target, or target VERSION is lesser) or source (missing on source, or source VERSION is lesser). Null when both rows exist and VERSION is equal, absent, or unusable — including payload-only and timestamp-only diffs',
     ds           TIMESTAMP_NTZ comment 'Pipeline run time. Weekly backfill uses the Backfila CSV filename stamp (UTC yyyyMMddHHmmss, second precision) so reruns do not collide; 4h DAG uses window start'
  )

comment = 'Table containing all the mismatched data from all pipeline runs for all DB tables to be validated'
;
