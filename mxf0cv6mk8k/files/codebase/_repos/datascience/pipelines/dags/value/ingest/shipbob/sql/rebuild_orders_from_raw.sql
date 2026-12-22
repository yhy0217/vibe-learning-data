-- One row per order.
--
-- Recipient name and email are deliberately not projected. Nothing downstream needs
-- to identify the retailer contact, and this table has no column-level access
-- control; both remain in SHIPBOB_RAW_ORDERS.RAW_PAYLOAD, which can be granted
-- separately. SHIPBOB_RAW_ORDERS is upserted on (user_id, order_id), so it
-- already holds exactly one row per order carrying that order's latest payload.
with raw as (
    select
          user_id
        , order_id
        , parse_json(raw_payload) as payload
        , _inserted_at
    from __SCHEMA__.shipbob_raw_orders
)
select
      order_id
    , user_id
    , payload['order_number']::varchar                                  as order_number
    , payload['reference_id']::varchar                                  as reference_id
    , payload['status']::varchar                                        as status
    , payload['type']::varchar                                          as order_type
    , try_to_timestamp_ntz(payload['created_date']::varchar)            as created_date
    , try_to_timestamp_ntz(payload['purchase_date']::varchar)           as purchase_date
    , payload['shipping_method']::varchar                               as shipping_method
    , payload['gift_message']::varchar                                  as gift_message
    , payload['channel']['id']::varchar                                 as channel_id
    , payload['channel']['name']::varchar                               as channel_name
    , payload['financials']['total_price']::float                       as total_price
    , payload['recipient']['address']['city']::varchar                  as recipient_city
    , payload['recipient']['address']['state']::varchar                 as recipient_state
    , payload['recipient']['address']['zip_code']::varchar              as recipient_zip_code
    , payload['recipient']['address']['country']::varchar               as recipient_country
    , payload['recipient']['address']['company_name']::varchar          as recipient_company_name
    , payload['shipping_terms']['carrier_type']::varchar                as shipping_carrier_type
    , payload['shipping_terms']['payment_term']::varchar                as shipping_payment_term
    , coalesce(array_size(payload['shipments']), 0)                     as n_shipments
    , nullif(to_json(payload['products']), 'null')                      as order_products_json
    , nullif(to_json(payload['retailer_program_data']), 'null')         as retailer_program_data_json
    , nullif(to_json(payload['tags']), 'null')                          as tags_json
    , _inserted_at
from raw
