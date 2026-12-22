-- Every receiving order landed in raw has a typed row. The typed rebuild has no
-- filter, so a shortfall here means a parse failure dropped rows.
select count(*) = 0
from __SCHEMA__.shipbob_raw_warehouse_receiving_orders r
    left join __SCHEMA__.shipbob_warehouse_receiving_orders o
        on o.user_id = r.user_id
        and o.wro_id = r.wro_id
where o.wro_id is null
