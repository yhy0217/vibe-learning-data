-- One row per element of each box's `box_items`, typed as-is. ShipBob does not key
-- the array: the full history holds boxes that list one item per lot (sometimes with
-- only a lot date), and boxes that repeat an item outright, once received and once
-- not. The grain is therefore the element's position, `box_item_index`, and the
-- contract asserts (user_id, wro_id, box_id, box_item_index) is unique. No dedupe, so
-- every element in the payload is a row and readers aggregate by item.
--
-- Plain flatten (no outer): a box with no items yields no item rows.
with raw as (
    select
          user_id
        , wro_id
        , box_id
        , parse_json(raw_payload) as payload
    from __SCHEMA__.shipbob_raw_warehouse_receiving_order_boxes
)
select
      raw.box_id                                           as box_id
    , i.index                                              as box_item_index
    , i.value['inventory_id']::varchar                     as inventory_id
    , raw.wro_id                                           as wro_id
    , raw.user_id                                          as user_id
    , i.value['lot_number']::varchar                       as lot_number
    , try_to_timestamp_ntz(i.value['lot_date']::varchar)   as lot_date
    , i.value['quantity']::number                          as quantity
    , i.value['received_quantity']::number                 as received_quantity
    , i.value['stowed_quantity']::number                   as stowed_quantity
    , current_timestamp()::timestamp_ntz                   as _inserted_at
from raw
    join lateral flatten(input => raw.payload['box_items']) i
