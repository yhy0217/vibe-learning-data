-- One row per product per shipment.
--
-- Plain flatten on shipments and products, so a shipment carrying no products yields
-- no line-item rows at all — it still appears in SHIPBOB_SHIPMENTS. That is the
-- whole point of splitting the two tables: flattening straight to line items would
-- have to emit an all-null product row instead, putting nulls in the grain.
--
-- outer => true on inventory_items, because a product with no inventory items is a
-- real line item whose quantity is simply unknown; dropping it would lose the SKU.
--
-- try_to_number, so one malformed quantity nulls that line rather than failing the
-- whole rebuild. The iff is load-bearing: sum() skips nulls, so without it a line with
-- one good and one unparseable quantity would return the partial sum and read as a
-- valid undercount. Nulling the whole aggregate instead trips the contract check that
-- QUANTITY is null only where N_INVENTORY_ITEMS is 0.
with raw as (
    select
          user_id
        , order_id
        , parse_json(raw_payload) as payload
        , _inserted_at
    from __SCHEMA__.shipbob_raw_orders
)
select
      s.value['id']::varchar                                 as shipment_id
    , p.value['id']::varchar                                 as product_id
    , raw.order_id                                           as order_id
    , raw.user_id                                            as user_id
    , p.value['sku']::varchar                                as sku
    , p.value['name']::varchar                               as product_name
    , p.value['reference_id']::varchar                       as reference_id
    , iff(count_if(ii.value is not null
                   and try_to_number(ii.value['quantity']::varchar) is null) > 0
        , null
        , sum(try_to_number(ii.value['quantity']::varchar)))     as quantity
    , iff(count_if(ii.value is not null
                   and try_to_number(ii.value['quantity_committed']::varchar) is null) > 0
        , null
        , sum(try_to_number(ii.value['quantity_committed']::varchar))) as quantity_committed
    , count(ii.value)                                        as n_inventory_items
    , nullif(to_json(p.value['inventory_items']), 'null')    as inventory_items_json
    , raw._inserted_at                                       as _inserted_at
from raw
    join lateral flatten(input => raw.payload['shipments']) s
    join lateral flatten(input => s.value['products']) p
    join lateral flatten(input => p.value['inventory_items'], outer => true) ii
group by 1, 2, 3, 4, 5, 6, 7, 11, 12
