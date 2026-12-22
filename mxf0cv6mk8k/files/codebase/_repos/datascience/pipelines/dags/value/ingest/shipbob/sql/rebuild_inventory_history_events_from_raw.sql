-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

-- One row per inventory history event.
--
-- Each event moves units from a "from" side (ShipBob's `decrement`) to a "to" side
-- (`increment`). Either side can be null: a receipt or restock has only a "to", and a
-- spot-check loss only a "from". A transfer between buildings has a different
-- fulfillment center on each side. SHIPBOB_RAW_INVENTORY_HISTORY_EVENTS is upserted on
-- the event id, so it already holds one row per event.
--
-- IDs are varchar to join the other RAW_SHIPBOB tables, which land ShipBob ids as text.
-- ShipBob uses location_id 0 for "no bin"; it is nulled so joins on it do not
-- collapse unrelated events together. ShipBob's `shipbob_order_id` holds a shipment id
-- (it matches SHIPBOB_SHIPMENTS.SHIPMENT_ID, not SHIPBOB_ORDERS.ORDER_ID), so it is
-- renamed.
with raw as (
    select
          inventory_audit_event_id
        , user_id
        , parse_json(raw_payload) as payload
        , _inserted_at
    from __SCHEMA__.shipbob_raw_inventory_history_events
)

, refs as (
    select
          r.inventory_audit_event_id
        , max(iff(f.value['key']::varchar = 'binNumber', f.value['value']::varchar, null))           as bin_number
        , max(iff(f.value['key']::varchar = 'pickTripId', f.value['value']::varchar, null))          as pick_trip_id
        , max(iff(f.value['key']::varchar = 'wasRobotAssisted', f.value['value']::boolean, null))    as was_robot_assisted
        , max(iff(f.value['key']::varchar = 'spotCheckReasonName', f.value['value']::varchar, null)) as spot_check_reason
    from raw r
        , lateral flatten(input => r.payload['additional_reference']) f
    group by 1
)

select
      r.inventory_audit_event_id
    , r.user_id
    , try_to_timestamp_ntz(r.payload['event_datetime']::varchar)                 as event_at
    , r.payload['event_category']::varchar                                       as event_category
    , r.payload['inventory_id']::varchar                                         as inventory_id
    , coalesce(
          r.payload['increment']['sku']::varchar
        , r.payload['decrement']['sku']::varchar
      )                                                                          as sku
    , r.payload['shipbob_order_id']::varchar                                     as shipbob_shipment_id
    , nullif(r.payload['primary_reference']['type']::varchar, '')                as primary_reference_type
    , nullif(r.payload['primary_reference']['value']::varchar, '')               as primary_reference_value
    , r.payload['decrement']['facility_id']::varchar                             as from_fulfillment_center_id
    , nullif(r.payload['decrement']['location_id']::varchar, '0')                as from_location_id
    , r.payload['decrement']['operational_stage']['description']::varchar        as from_operational_stage
    , r.payload['decrement']['inventory_status']::varchar                        as from_inventory_status
    , r.payload['decrement']['quantity_change']::number                          as from_quantity_change
    , r.payload['decrement']['committed_quantity_change']::number                as from_committed_quantity_change
    , r.payload['decrement']['lot_number']::varchar                              as from_lot_number
    , try_to_date(r.payload['decrement']['expiration_date']::varchar, 'YYYY-MM-DD"T"HH24:MI:SS') as from_expiration_date
    , r.payload['increment']['facility_id']::varchar                             as to_fulfillment_center_id
    , nullif(r.payload['increment']['location_id']::varchar, '0')                as to_location_id
    , r.payload['increment']['operational_stage']['description']::varchar        as to_operational_stage
    , r.payload['increment']['inventory_status']::varchar                        as to_inventory_status
    , r.payload['increment']['quantity_change']::number                          as to_quantity_change
    , r.payload['increment']['committed_quantity_change']::number                as to_committed_quantity_change
    , r.payload['increment']['lot_number']::varchar                              as to_lot_number
    , try_to_date(r.payload['increment']['expiration_date']::varchar, 'YYYY-MM-DD"T"HH24:MI:SS') as to_expiration_date
    , refs.bin_number
    , refs.pick_trip_id
    , refs.was_robot_assisted
    , refs.spot_check_reason
    , nullif(to_json(r.payload['additional_reference']), 'null')                 as additional_reference_json
    , r._inserted_at
from raw r
    left join refs
        on refs.inventory_audit_event_id = r.inventory_audit_event_id
