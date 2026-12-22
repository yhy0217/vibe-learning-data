-- Identifiers are substituted when the DAG is parsed, not from dag_run.conf.
select
      entity_id
from __DRIFT_SCHEMA__.__DRIFT_TABLE__
where table_name = '__TABLE_NAME__'
  and entity_id is not null
  and trim(entity_id) != ''
order by entity_id
