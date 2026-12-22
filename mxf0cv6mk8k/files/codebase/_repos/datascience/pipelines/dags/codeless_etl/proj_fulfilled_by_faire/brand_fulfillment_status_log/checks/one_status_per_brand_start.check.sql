-- owner: alexandra.cerf@faire.com
-- owning_pod_path: Strategy and Analytics R&D > Value > Fulfillment

-- Every brand must have one authoritative status at each effective timestamp.
select
    count(*) = count(distinct concat(
        brand_id::varchar
      , '|'
      , to_varchar(status_start_at, 'YYYY-MM-DD HH24:MI:SS.FF9')
    )) as check_passes
from {{ params.table }}
