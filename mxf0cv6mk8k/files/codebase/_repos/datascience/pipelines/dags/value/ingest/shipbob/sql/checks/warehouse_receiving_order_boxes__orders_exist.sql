-- Every box belongs to a receiving order the header table knows. Boxes are only ever
-- fetched for (user_id, wro_id) pairs read from that table, and raw rows are never
-- deleted, so a miss means the header lost an order this run.
select count(*) = 0
from __SCHEMA__.shipbob_warehouse_receiving_order_boxes b
    left join __SCHEMA__.shipbob_warehouse_receiving_orders o
        on o.user_id = b.user_id
        and o.wro_id = b.wro_id
where o.wro_id is null
