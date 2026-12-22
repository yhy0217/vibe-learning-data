-- One row per box on a receiving order: the box's scalar fields typed from the latest
-- payload. Nothing is derived, filtered or defaulted; `box_items` is the box items
-- table. SHIPBOB_RAW_WAREHOUSE_RECEIVING_ORDER_BOXES is replaced per fetched order and
-- keyed on (user_id, wro_id, box_id), so it already holds exactly one row per box.
--
-- The three timestamps are ShipBob's own (arrived_date, counting_started_date,
-- received_date) and are exposed as such; see
-- docs/explanation/shipbob-warehouse-receiving-order-box-timestamps.md for what each
-- measures and what the API does not provide.
with raw as (
    select
          user_id
        , wro_id
        , box_id
        , parse_json(raw_payload) as payload
    from __SCHEMA__.shipbob_raw_warehouse_receiving_order_boxes
)
select
      box_id
    , wro_id
    , user_id
    , payload['box_number']::number                                   as box_number
    , payload['box_status']::varchar                                  as box_status
    , payload['tracking_number']::varchar                             as tracking_number
    , try_to_timestamp_ntz(payload['arrived_date']::varchar)          as arrived_date
    , try_to_timestamp_ntz(payload['counting_started_date']::varchar) as counting_started_date
    , try_to_timestamp_ntz(payload['received_date']::varchar)         as received_date
    , current_timestamp()::timestamp_ntz                              as _inserted_at
from raw
