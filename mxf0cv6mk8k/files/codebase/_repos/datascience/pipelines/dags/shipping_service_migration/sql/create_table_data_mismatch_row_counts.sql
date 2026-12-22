CREATE TABLE IF NOT EXISTS {{ params.table }}
  (
     table_name   VARCHAR comment 'The name of the DB table where the mismatched data is on',
     row_count    BIGINT comment 'The count of the exported rows in a DAG run',
     ds           TIMESTAMP_NTZ comment 'Pipeline run time'
  )

comment = 'Table containing the row counts of the exported mismatched rows from all pipeline runs for all DB tables'
;
