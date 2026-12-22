-- One row per shipment. Plain flatten (no outer): an order with no shipments yields
-- no shipment rows.
with raw as (
    select
          user_id
        , order_id
        , parse_json(raw_payload) as payload
        , _inserted_at
    from __SCHEMA__.shipbob_raw_orders
)
select
      s.value['id']::varchar                                            as shipment_id
    , raw.order_id                                                      as order_id
    , raw.user_id                                                       as user_id
    , s.value['reference_id']::varchar                                  as reference_id
    , s.value['status']::varchar                                        as status
    , try_to_timestamp_ntz(s.value['created_date']::varchar)            as created_date
    , try_to_timestamp_ntz(s.value['last_update_at']::varchar)          as last_update_at
    , try_to_timestamp_ntz(s.value['estimated_fulfillment_date']::varchar) as estimated_fulfillment_date
    , s.value['estimated_fulfillment_date_status']::varchar             as estimated_fulfillment_date_status
    , try_to_timestamp_ntz(s.value['actual_fulfillment_date']::varchar) as actual_fulfillment_date
    , try_to_timestamp_ntz(s.value['delivery_date']::varchar)           as delivery_date
    , s.value['ship_option']::varchar                                   as ship_option
    , s.value['package_material_type']::varchar                         as package_material_type
    , s.value['require_signature']::boolean                             as require_signature
    , s.value['insurance_value']::float                                 as insurance_value
    , s.value['invoice_amount']::float                                  as invoice_amount
    , s.value['invoice_currency_code']::varchar                         as invoice_currency_code
    , s.value['is_tracking_uploaded']::boolean                          as is_tracking_uploaded
    , try_to_timestamp_ntz(s.value['last_tracking_update_at']::varchar) as last_tracking_update_at
    , s.value['location']['id']::varchar                                as location_id
    , s.value['location']['name']::varchar                              as location_name
    , s.value['zone']['id']::number                                      as zone_id
    , s.value['measurements']['length_in']::float                       as measurement_length_in
    , s.value['measurements']['width_in']::float                        as measurement_width_in
    , s.value['measurements']['depth_in']::float                        as measurement_depth_in
    , s.value['measurements']['total_weight_oz']::float                 as measurement_total_weight_oz
    , s.value['tracking']['carrier']::varchar                           as carrier
    , s.value['tracking']['carrier_service']::varchar                   as carrier_service
    , s.value['tracking']['tracking_number']::varchar                   as tracking_number
    , s.value['tracking']['tracking_url']::varchar                      as tracking_url
    , try_to_timestamp_ntz(s.value['tracking']['shipping_date']::varchar) as shipping_date
    , s.value['recipient']['address']['city']::varchar                  as recipient_city
    , s.value['recipient']['address']['state']::varchar                 as recipient_state
    , s.value['recipient']['address']['zip_code']::varchar              as recipient_zip_code
    , s.value['recipient']['address']['country']::varchar               as recipient_country
    , coalesce(array_size(s.value['products']), 0)                      as n_products
    , nullif(to_json(s.value['status_details']), 'null')                as status_details_json
    , raw._inserted_at                                                  as _inserted_at
from raw
    join lateral flatten(input => raw.payload['shipments']) s
