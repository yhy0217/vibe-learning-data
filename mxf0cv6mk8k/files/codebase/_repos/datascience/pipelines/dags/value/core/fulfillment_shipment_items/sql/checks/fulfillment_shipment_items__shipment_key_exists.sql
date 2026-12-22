-- Every item resolves its parent shipment. An item created after the parent's rebuild
-- has no parent yet and reads '-1', so only items older than a day are checked.
select count_if(fulfillment_shipment_key = '-1') = 0 as check_passes
from core_value.fulfillment_shipment_items
where fulfillment_shipment_item_key != '-1'
    and created_at < dateadd(day, -1, current_timestamp())
