/*
    Current-run stale-MySQL primary keys for one mismatch-DAG table.

    Mirror of fill_shipping_crdb_drift_ids_for_run.sql for the other side:
    stale_db = 'source' rows are healed CRDB -> MySQL by shipping Backfila
    (BackfillMysqlDriftIdList). Same ds / table_name substitution rules.

    Rows missing on MySQL export too; the heal inserts them. An identifier
    also labeled 'target' in the same ds is dropped here because the
    stale-CRDB export keeps it (prefer 'target').
*/

select
      m.table_name
    , m.identifier as entity_id
from __MISMATCH_SCHEMA__.__MISMATCH_TABLE__ m
where m.ds = '__DS_EXPR__'::timestamp_ntz
  and m.table_name = '__TABLE_NAME__'
  and m.identifier is not null
  and trim(m.identifier) != ''
  and m.stale_db = 'source'
  and not (__MISSING_ONLY_PREDICATE__)
  and not exists (
      select 1
      from __MISMATCH_SCHEMA__.__MISMATCH_TABLE__ t
      where t.ds = m.ds
        and t.table_name = m.table_name
        and t.identifier = m.identifier
        and t.stale_db = 'target'
  )
group by 1, 2
