-- One row per element of each receiving order's `inventory_quantities`, typed as-is.
-- No dedupe: the contract asserts (user_id, wro_id, inventory_id) is unique, so a
-- payload that lists an item twice fails loudly instead of being silently collapsed.
--
-- Plain flatten (no outer): an order with no items yields no item rows.
with raw as (
    select
          user_id
        , wro_id
        , parse_json(raw_payload) as payload
    from __SCHEMA__.shipbob_raw_warehouse_receiving_orders
)
select
      raw.wro_id                               as wro_id
    , i.value['inventory_id']::varchar         as inventory_id
    , raw.user_id                              as user_id
    , i.value['sku']::varchar                  as sku
    , i.value['expected_quantity']::number     as expected_quantity
    , i.value['received_quantity']::number     as received_quantity
    , i.value['stowed_quantity']::number       as stowed_quantity
    , current_timestamp()::timestamp_ntz       as _inserted_at
from raw
    join lateral flatten(input => raw.payload['inventory_quantities']) i
