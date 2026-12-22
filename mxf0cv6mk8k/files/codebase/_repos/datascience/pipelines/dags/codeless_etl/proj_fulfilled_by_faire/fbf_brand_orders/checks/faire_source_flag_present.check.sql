-- owner: alexandra.cerf@faire.com
-- owning_pod_path: Strategy and Analytics R&D > Value > Fulfillment

/*
  order_type comes from production.brand_orders.is_faire_source through a left
  join. A row missing from production (replication lag, dropped rows) leaves
  the flag null and order_type 'unknown'; fail rather than publish it, since
  Faire Source counts downstream would silently drop those orders.
*/

select
	count_if(order_type not in ('faire_source', 'fbf')) = 0 as check_passes
from {{ params.table }}
