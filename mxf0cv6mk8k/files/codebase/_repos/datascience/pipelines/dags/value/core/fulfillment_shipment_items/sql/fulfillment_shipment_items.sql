-- One row per item on an outbound Fulfilled by Faire shipment. Column names follow
-- shipping.fulfillment_shipment_items.
--
-- Every join is a left join, so the grain stays one row per shipment item and a missing
-- upstream nulls columns instead of dropping the item.

with batch_brand_orders_by_option as (
    -- One row per (fulfillment_order_token, product_option_token) with at least one
    -- active member. Keeping multi-member rows with brand_order_token null lets the
    -- main query skip the delinked fallback when multiple active members hold the
    -- option, so an ambiguous option still fails the contract.
    select
          bo.fulfillment_order_token
        , oi.product_option_token
        , iff(count(distinct bo.token) = 1, any_value(bo.token), null) as brand_order_token
        , count(distinct bo.token)                                     as active_member_count
    from production.brand_orders bo
        join production.order_items oi
            on oi.brand_order_id = bo.id
    where bo.fulfillment_order_token is not null
    group by 1, 2
)

, batch_delinked_brand_orders_by_option as (
    -- Canceling an order item moves it off its brand order, keeping the old one in
    -- delinked_brand_order_id, while the request still lists it. Fallback only, under
    -- the same one-member rule.
    select
          bo.fulfillment_order_token
        , oi.product_option_token
        , any_value(bo.token) as brand_order_token
    from production.brand_orders bo
        join production.order_items oi
            on oi.delinked_brand_order_id = bo.id
    where bo.fulfillment_order_token is not null
    group by 1, 2
    having count(distinct bo.token) = 1
)

select
      md5(fsi.token)                                    as fulfillment_shipment_item_key
    , fsi.token                                         as fulfillment_shipment_item_token
    -- Foreign keys are taken from the owning table, never recomputed, per
    -- docs/explanation/key-id-token-conventions.md. '-1' when unresolved.
    , coalesce(cfs.fulfillment_shipment_key, '-1')      as fulfillment_shipment_key
    , coalesce(ii.fulfillment_inventory_item_key, '-1') as fulfillment_inventory_item_key
    -- From the parent fact, not re-derived from shipbob_shipments, so the two facts
    -- cannot disagree.
    , coalesce(cfs.fulfillment_brand_key, '-1')         as fulfillment_brand_key
    , coalesce(cfs.fulfillment_center_key, '-1')        as fulfillment_center_key
    , fs.external_shipment_id                           as shipbob_shipment_id
    , m.vendor_inventory_id                             as shipbob_inventory_id
    -- A batched request ships several brand orders under the fulfillment order's token,
    -- which the backend marks by the two being equal, and merges their items by product
    -- option. The member holding the item's product option is its brand order, else the
    -- member a canceled item of that option left when no active member holds it. Null,
    -- failing the contract, if no single member resolves.
    , coalesce(
          boo.brand_order_token
        , iff(boo.active_member_count is null, bdo.brand_order_token, null)
        , nullif(fr.source_order_reference_id, fr.fulfillment_order_token)
      )                                                 as brand_order_token
    , fsi.fulfillment_request_item_token                as fulfillment_request_item_token
    , m.product_option_token                            as product_option_token
    , m.product_token                                   as product_token
    , fri.item_type                                     as item_type
    , fsi.quantity                                      as quantity
    -- shipping.fulfillment_shipment_items.created_at is TIMESTAMP_NTZ (no tz cast like
    -- the old production.* view applied); cast to LTZ to keep the contract's type.
    , fsi.created_at::timestamp_ltz                     as created_at
    , current_timestamp()::timestamp_ntz                as _inserted_at
from shipping.fulfillment_shipment_items fsi
    left join shipping.fulfillment_shipments fs
        on fs.token = fsi.fulfillment_shipment_token
    left join shipping.fulfillment_requests fr
        on fr.token = fs.fulfillment_request_token
    left join shipping.fulfillment_request_items fri
        on fri.token = fsi.fulfillment_request_item_token
    -- On the vendor match, not the SKU: it names the exact ShipBob inventory item.
    left join shipping.fulfillment_product_vendor_matches m
        on m.token = fri.fulfillment_product_vendor_match_token
    left join batch_brand_orders_by_option boo
        on fr.source_order_reference_id = fr.fulfillment_order_token
        and boo.fulfillment_order_token = fr.fulfillment_order_token
        and boo.product_option_token = m.product_option_token
    left join batch_delinked_brand_orders_by_option bdo
        on fr.source_order_reference_id = fr.fulfillment_order_token
        and bdo.fulfillment_order_token = fr.fulfillment_order_token
        and bdo.product_option_token = m.product_option_token
    left join core_value.fulfillment_inventory_items ii
        on ii.shipbob_inventory_id = m.vendor_inventory_id
    left join core_value.fulfillment_shipments cfs
        on cfs.fulfillment_shipment_token = fsi.fulfillment_shipment_token

union all

-- Null record; see docs/explanation/key-id-token-conventions.md.
select
      '-1'                                              as fulfillment_shipment_item_key
    , null                                              as fulfillment_shipment_item_token
    , '-1'                                              as fulfillment_shipment_key
    , '-1'                                              as fulfillment_inventory_item_key
    , '-1'                                              as fulfillment_brand_key
    , '-1'                                              as fulfillment_center_key
    , null                                              as shipbob_shipment_id
    , null                                              as shipbob_inventory_id
    , null                                              as brand_order_token
    , null                                              as fulfillment_request_item_token
    , null                                              as product_option_token
    , null                                              as product_token
    , null                                              as item_type
    , null                                              as quantity
    , null                                              as created_at
    , current_timestamp()::timestamp_ntz                as _inserted_at
