-- One row per outbound shipment of a Fulfilled by Faire order, leaving a fulfillment
-- center for the retailer. Column names follow shipping.fulfillment_shipments.
--
-- Every join is a left join, so the grain stays one row per fulfillment shipment and a
-- missing upstream nulls columns instead of dropping the shipment.

-- The backend builds a batched request from the brand orders still attached to the
-- fulfillment order, so these are its members.
with batch_members as (
    select
          bo.fulfillment_order_token                             as fulfillment_order_token
        , array_agg(bo.token) within group (order by bo.token)  as brand_order_tokens
    from production.brand_orders bo
    where bo.fulfillment_order_token in (
        select fr.fulfillment_order_token
        from shipping.fulfillment_requests fr
        where fr.source_order_reference_id = fr.fulfillment_order_token
    )
    group by bo.fulfillment_order_token
)

select
      md5(fs.token)                       as fulfillment_shipment_key
    , fs.token                            as fulfillment_shipment_token
    -- From the backend, not shipbob_shipments: this stays populated when ShipBob has
    -- not reported the shipment, which is exactly when you need it to investigate.
    , fs.external_shipment_id             as shipbob_shipment_id
    -- '-1' sentinel, never null, per docs/explanation/key-id-token-conventions.md.
    , coalesce(fc.fulfillment_center_key, '-1') as fulfillment_center_key
    , coalesce(fb.fulfillment_brand_key, '-1')  as fulfillment_brand_key
    -- A batched request ships several brand orders as one shipment and names the
    -- fulfillment order in their place; the backend marks it by the two being equal.
    -- No single brand order applies, so it is null and batched_brand_order_tokens
    -- lists them; that column is null on an unbatched shipment.
    , nullif(fr.source_order_reference_id, fr.fulfillment_order_token) as brand_order_token
    , iff(
        fr.source_order_reference_id = fr.fulfillment_order_token
        , bm.brand_order_tokens
        , null
    )                                     as batched_brand_order_tokens
    , fr.source_order_reference_id = fr.fulfillment_order_token as is_batched
    , fr.fulfillment_order_token          as fulfillment_order_token
    , fs.fulfillment_request_token        as fulfillment_request_token
    , fs.shipment_token                   as shipment_token
    , fs.fulfillment_shipment_status      as status
    , fs.carrier                          as carrier
    -- Moves to fulfillment_shipments once the backend carries it.
    , sbs.carrier_service                 as carrier_service
    , fs.fulfillment_cost_minor           as cost
    , a.country                           as destination_country
    , sbs.zone_id                         as destination_zone
    , a.postal_code                       as destination_zip
    -- ShipBob reports the shipped package already in ounces and inches. It calls the
    -- third dimension depth; this table follows the backend's height.
    , sbs.measurement_total_weight_oz     as actual_weight_oz
    , sbs.measurement_length_in           as actual_length_in
    , sbs.measurement_width_in            as actual_width_in
    , sbs.measurement_depth_in            as actual_height_in
    , s.in_transit_at::timestamp_ltz      as in_transit_at
    , s.delivered_at::timestamp_ltz       as delivered_at
    , current_timestamp()::timestamp_ntz  as _inserted_at
from shipping.fulfillment_shipments fs
    left join shipping.fulfillment_requests fr
        on fs.fulfillment_request_token = fr.token
    left join batch_members bm
        on fr.fulfillment_order_token = bm.fulfillment_order_token
    -- The address on the request, not the brand order: it is what was sent to ShipBob,
    -- it stays put if the brand order's address is edited afterwards, and a batched
    -- request has no brand order to read. The backend batches only brand orders that
    -- share one address, so it is every member's address too.
    left join production.addresses a
        on fr.shipping_address_token = a.token
    left join shipping.shipments s
        on fs.shipment_token = s.token
    -- One row per shipment, so the account, center, service and measurements all come
    -- across without aggregation.
    left join raw_shipbob.shipbob_shipments sbs
        on sbs.shipment_id = fs.external_shipment_id
    -- On the ShipBob account, not bo.brand_token: fulfillment_brands is one row per
    -- account, and a Faire brand can hold more than one.
    left join core_value.fulfillment_brands fb
        on fb.shipbob_brand_id = sbs.user_id
    left join core_value.fulfillment_centers fc
        on fc.shipbob_fc_id = sbs.location_id

union all

-- Null record; see docs/explanation/key-id-token-conventions.md.
select
      '-1'                                as fulfillment_shipment_key
    , null                                as fulfillment_shipment_token
    , null                                as shipbob_shipment_id
    , '-1'                                as fulfillment_center_key
    , '-1'                                as fulfillment_brand_key
    , null                                as brand_order_token
    , null                                as batched_brand_order_tokens
    , null                                as is_batched
    , null                                as fulfillment_order_token
    , null                                as fulfillment_request_token
    , null                                as shipment_token
    , null                                as status
    , null                                as carrier
    , null                                as carrier_service
    , null                                as cost
    , null                                as destination_country
    , null                                as destination_zone
    , null                                as destination_zip
    , null                                as actual_weight_oz
    , null                                as actual_length_in
    , null                                as actual_width_in
    , null                                as actual_height_in
    , null                                as in_transit_at
    , null                                as delivered_at
    , current_timestamp()::timestamp_ntz  as _inserted_at
