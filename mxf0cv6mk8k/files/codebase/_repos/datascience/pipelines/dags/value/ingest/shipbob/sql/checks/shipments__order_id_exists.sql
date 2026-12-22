-- Every shipment must belong to an order in SHIPBOB_ORDERS, for the same
-- same-vintage reason as line_items__shipment_id_exists.
select count(*) = 0
from __SCHEMA__.shipbob_shipments s
    left join __SCHEMA__.shipbob_orders o
        on s.order_id = o.order_id
       and s.user_id = o.user_id
where o.order_id is null
