-- Every line item must belong to a shipment in SHIPBOB_SHIPMENTS. Both tables
-- rebuild from the same raw snapshot, so an orphan means the two rebuilds read
-- different vintages of RAW_ORDERS, not a genuine gap in the API payload.
select count(*) = 0
from __SCHEMA__.shipbob_shipment_line_items li
    left join __SCHEMA__.shipbob_shipments s
        on li.shipment_id = s.shipment_id
where s.shipment_id is null
