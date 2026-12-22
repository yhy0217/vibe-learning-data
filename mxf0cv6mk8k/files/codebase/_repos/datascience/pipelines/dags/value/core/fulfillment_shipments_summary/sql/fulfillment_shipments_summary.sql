-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- One row per core_value.fulfillment_shipments row, with what ShipBob billed to ship it
-- from core_value.fulfillment_invoice_transactions_by_shipment alongside, and a few
-- hand-picked columns of its fulfillment center and brand.
--
-- Driven from the shipments fact with a left join: the rollup has only billed
-- shipments, so a shipment ShipBob has not invoiced, and the '-1' null record, keep
-- their rows with null cost. Each dimension is one row per key, null record included,
-- so no join changes the row count; a shipment whose center or brand did not resolve
-- reads null for the columns of that dimension.
select
      fs.fulfillment_shipment_key                     as fulfillment_shipment_key
    , fs.fulfillment_shipment_token                   as fulfillment_shipment_token
    , fs.shipbob_shipment_id                          as shipbob_shipment_id
    , fs.fulfillment_center_key                       as fulfillment_center_key
    , fc.shipbob_fc_id                                as shipbob_fc_id
    , fc.fulfillment_center_token                     as fulfillment_center_token
    , fc.name                                         as fulfillment_center_name
    , fc.state                                        as fulfillment_center_state
    , fs.fulfillment_brand_key                        as fulfillment_brand_key
    , fb.shipbob_brand_id                             as shipbob_brand_id
    , fb.brand_token                                  as brand_token
    , fb.faire_brand_id                               as faire_brand_id
    , fb.brand_name                                   as brand_name
    , fs.brand_order_token                            as brand_order_token
    , fs.batched_brand_order_tokens                   as batched_brand_order_tokens
    , fs.is_batched                                   as is_batched
    , fs.fulfillment_order_token                      as fulfillment_order_token
    , fs.fulfillment_request_token                    as fulfillment_request_token
    , fs.shipment_token                               as shipment_token
    , fs.status                                       as status
    , fs.carrier                                      as carrier
    , fs.carrier_service                              as carrier_service
    , fs.cost                                         as cost
    , fs.destination_country                          as destination_country
    , fs.destination_zone                             as destination_zone
    , fs.destination_zip                              as destination_zip
    , fs.actual_weight_oz                             as actual_weight_oz
    , fs.actual_length_in                             as actual_length_in
    , fs.actual_width_in                              as actual_width_in
    , fs.actual_height_in                             as actual_height_in
    , fs.in_transit_at                                as in_transit_at
    , fs.delivered_at                                 as delivered_at
    , b.shipbob_billed_shipping_cost                  as shipbob_billed_shipping_cost
    , b.shipbob_billed_base_shipping_cost             as shipbob_billed_base_shipping_cost
    , b.shipbob_billed_fuel_surcharge                 as shipbob_billed_fuel_surcharge
    , b.shipbob_billed_residential_surcharge          as shipbob_billed_residential_surcharge
    , b.shipbob_billed_additional_handling_surcharge  as shipbob_billed_additional_handling_surcharge
    , b.shipbob_billed_large_package_surcharge        as shipbob_billed_large_package_surcharge
    , b.shipbob_billed_peak_surcharge                 as shipbob_billed_peak_surcharge
    , b.shipbob_billed_other_surcharges               as shipbob_billed_other_surcharges
    , b.shipbob_billed_shipping_credits               as shipbob_billed_shipping_credits
    , b.shipbob_last_invoiced_date                    as shipbob_last_invoiced_date
    , current_timestamp()::timestamp_ntz              as _inserted_at
from core_value.fulfillment_shipments fs
    left join core_value.fulfillment_invoice_transactions_by_shipment b
        on b.fulfillment_shipment_key = fs.fulfillment_shipment_key
    left join core_value.fulfillment_centers fc
        on fc.fulfillment_center_key = fs.fulfillment_center_key
    left join core_value.fulfillment_brands fb
        on fb.fulfillment_brand_key = fs.fulfillment_brand_key
