-- One row per receiving order: the order's scalar fields and its nested
-- fulfillment_center, typed from the latest payload. Nothing is derived, filtered
-- or defaulted; `inventory_quantities` and `status_history` are the items and status
-- history tables. SHIPBOB_RAW_WAREHOUSE_RECEIVING_ORDERS is upserted on
-- (user_id, wro_id), so it already holds exactly one row per order and account.
with raw as (
    select
          user_id
        , wro_id
        , parse_json(raw_payload) as payload
    from __SCHEMA__.shipbob_raw_warehouse_receiving_orders
)
select
      wro_id
    , user_id
    , payload['status']::varchar                                        as status
    , payload['package_type']::varchar                                  as package_type
    , payload['box_packaging_type']::varchar                            as box_packaging_type
    , payload['purchase_order_number']::varchar                         as purchase_order_number
    , try_to_timestamp_ntz(payload['expected_arrival_date']::varchar)  as expected_arrival_date
    , try_to_timestamp_ntz(payload['insert_date']::varchar)            as insert_date
    , try_to_timestamp_ntz(payload['last_updated_date']::varchar)      as last_updated_date
    , try_to_timestamp_ntz(payload['external_sync_timestamp']::varchar) as external_sync_timestamp
    , payload['box_labels_uri']::varchar                                as box_labels_uri
    , payload['fulfillment_center']['id']::varchar                      as fc_id
    , payload['fulfillment_center']['name']::varchar                    as fc_name
    , payload['fulfillment_center']['address1']::varchar                as fc_address1
    , payload['fulfillment_center']['address2']::varchar                as fc_address2
    , payload['fulfillment_center']['city']::varchar                    as fc_city
    , payload['fulfillment_center']['state']::varchar                   as fc_state
    , payload['fulfillment_center']['zip_code']::varchar                as fc_zip_code
    , payload['fulfillment_center']['country']::varchar                 as fc_country
    , payload['fulfillment_center']['timezone']::varchar                as fc_timezone
    , current_timestamp()::timestamp_ntz                                as _inserted_at
from raw
