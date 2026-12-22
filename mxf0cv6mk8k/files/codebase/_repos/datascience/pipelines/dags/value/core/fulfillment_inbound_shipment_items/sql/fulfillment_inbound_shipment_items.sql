-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

-- One row per inventory item on an inbound shipment for Fulfilled by Faire.
--
-- Sourced from raw_shipbob.shipbob_warehouse_receiving_order_items until the backend is
-- backfilled. shipping.fulfillment_inbound_shipment_items is per container x item, so
-- the cutover groups it to this grain, and its token cannot key a row here.
--
-- Keys and quantities only: item attributes live on fulfillment_inventory_items,
-- shipment attributes on fulfillment_inbound_shipments.

select
    md5(concat_ws('|', i.wro_id, i.inventory_id))       as fulfillment_inbound_shipment_item_key
  , fis.fulfillment_inbound_shipment_key                as fulfillment_inbound_shipment_key
    -- '-1' sentinel, never null, per docs/explanation/key-id-token-conventions.md. Only
    -- items the brand deleted from ShipBob after cancelling their shipment.
  , coalesce(fii.fulfillment_inventory_item_key, '-1') as fulfillment_inventory_item_key
  , i.expected_quantity                                 as expected_quantity
  , i.received_quantity                                 as received_quantity
  , i.stowed_quantity                                   as stowed_quantity
  , i.received_quantity - i.expected_quantity           as discrepancy_quantity
  , current_timestamp()::timestamp_ntz                  as _inserted_at
from raw_shipbob.shipbob_warehouse_receiving_order_items i
    -- Inner, so the parent's exclusions (ShipBob's test shipment) carry over.
    join core_value.fulfillment_inbound_shipments fis
        on fis.shipbob_wro_id = i.wro_id
    left join core_value.fulfillment_inventory_items fii
        on fii.shipbob_inventory_id = i.inventory_id

union all

-- Null record; see docs/explanation/key-id-token-conventions.md.
select
    '-1'                                                as fulfillment_inbound_shipment_item_key
  , '-1'                                                as fulfillment_inbound_shipment_key
  , '-1'                                                as fulfillment_inventory_item_key
  , null                                                as expected_quantity
  , null                                                as received_quantity
  , null                                                as stowed_quantity
  , null                                                as discrepancy_quantity
  , current_timestamp()::timestamp_ntz                  as _inserted_at
