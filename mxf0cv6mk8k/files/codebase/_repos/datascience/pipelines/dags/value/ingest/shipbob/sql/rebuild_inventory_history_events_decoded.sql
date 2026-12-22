-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

-- Exploratory: ShipBob inventory history in plain warehouse terms. Not a source of
-- truth; activity labels and sentences are a reading aid and may change.
--
-- One row per event per warehouse it touched. Most events touch one warehouse; a
-- transfer between buildings gets a departure row at the sending one and an arrival
-- row at the receiving one, so on_hand_change sums correctly per warehouse.
--
-- Stages are ShipBob's operational stages: PendingStow = in a receiving/restock bin
-- waiting to be shelved, Ready = on a pickable shelf, Exception = on a shelf but
-- blocked, Picked = pulled for an order, InTransit = moving between buildings.
--
-- on_hand_change is the change in units physically held in the reporting building.
-- A pick moves stock from a shelf to Picked inside the same building, so it is 0;
-- units leave on shipment, which this feed does not record.
with facilities as (
    select
          shipbob_fc_id as fulfillment_center_id
        , name          as facility_name
    from core_value.fulfillment_centers
    where shipbob_fc_id is not null
)

, events as (
    select
          e.inventory_audit_event_id
        , e.user_id
        , e.event_at
        , e.event_category
        , e.inventory_id
        , e.sku
        , e.shipbob_shipment_id
        , e.primary_reference_type
        , e.primary_reference_value
        , iff(
              e.primary_reference_type in ('WroAndBox', 'WroBoxNumber')
            , split_part(split_part(e.primary_reference_value, ' | ', 1), ' ', 1)
            , null
          )                                                                    as wro_id
        , iff(
              e.primary_reference_type in ('WroAndBox', 'WroBoxNumber')
            , nullif(split_part(split_part(e.primary_reference_value, ' | ', 1), ' ', 2), '')
            , null
          )                                                                    as wro_box_number
        , iff(
              e.primary_reference_type = 'WroBoxNumber'
            , nullif(split_part(e.primary_reference_value, ' | ', 2), '')
            , null
          )                                                                    as receiving_issue
        , e.from_fulfillment_center_id
        , e.to_fulfillment_center_id
        , e.from_operational_stage                                             as from_stage
        , e.to_operational_stage                                               as to_stage
        , e.from_location_id
        , e.to_location_id
        , greatest(
              abs(coalesce(e.to_quantity_change, 0))
            , abs(coalesce(e.from_quantity_change, 0))
          )                                                                    as units
        , coalesce(e.to_quantity_change, 0)                                    as increment_quantity
        , coalesce(e.from_quantity_change, 0)                                  as decrement_quantity
        , e.bin_number
        , e.spot_check_reason
        , e.was_robot_assisted
        , e.pick_trip_id
    from __SCHEMA__.shipbob_inventory_history_events e
)

, warehouse_events as (
    select
          e.*
        , coalesce(e.to_fulfillment_center_id, e.from_fulfillment_center_id) as fulfillment_center_id
        , false                                                                as is_departure
        , iff(e.to_fulfillment_center_id = coalesce(e.to_fulfillment_center_id, e.from_fulfillment_center_id), e.increment_quantity, 0)
          + iff(e.from_fulfillment_center_id = coalesce(e.to_fulfillment_center_id, e.from_fulfillment_center_id), e.decrement_quantity, 0)
                                                                               as on_hand_change
    from events e

    union all

    select
          e.*
        , e.from_fulfillment_center_id                                         as fulfillment_center_id
        , true                                                                 as is_departure
        , e.decrement_quantity                                                 as on_hand_change
    from events e
    where e.from_fulfillment_center_id <> e.to_fulfillment_center_id
)

select
      e.event_at
    , coalesce(f.facility_name, e.fulfillment_center_id)                       as warehouse
    , case e.event_category
          when 'InventoryReceived'        then iff(e.on_hand_change < 0, 'Removed at receiving', 'Received')
          when 'ReceivingStow'            then 'Shelved'
          when 'KittingStow'              then 'Shelved after kitting'
          when 'OrderPicked'              then 'Picked for order'
          when 'InventoryRestocked'       then 'Returned to stock'
          when 'InventoryAdjusted'        then 'Spot check / adjustment'
          when 'InventoryFacilityUpdated' then iff(e.is_departure, 'Sent to another warehouse', 'Arrived from another warehouse')
          when 'AttributeUpdated'         then 'Attribute changed'
          else e.event_category
      end                                                                      as activity
    , case e.event_category
          when 'InventoryReceived' then
              iff(e.on_hand_change < 0, 'Removed ', 'Received ') || e.units || ' unit(s) '
              || iff(e.on_hand_change < 0, 'from', 'into') || ' receiving bin '
              || coalesce(e.bin_number, '?')
              || coalesce(' from WRO ' || e.wro_id, '')
              || coalesce(', box ' || e.wro_box_number, '')
              || coalesce(' -- ' || e.receiving_issue, '')
          when 'ReceivingStow' then
              'Moved ' || e.units || ' unit(s) from receiving onto shelf '
              || coalesce(e.to_location_id::varchar, '?')
              || iff(e.to_stage = 'Exception', ' (shelved as Exception, not pickable)', '')
          when 'KittingStow' then
              'Moved ' || e.units || ' unit(s) from kitting onto shelf '
              || coalesce(e.to_location_id::varchar, '?')
              || iff(e.primary_reference_type = 'KittingOrderId', ' for kitting order ' || e.primary_reference_value, '')
          when 'OrderPicked' then
              'Picked ' || e.units || ' unit(s) from bin ' || coalesce(e.bin_number, '?')
              || ' for ShipBob shipment ' || coalesce(e.shipbob_shipment_id, '?')
              || iff(e.from_stage = 'Exception', ' (from an Exception shelf)', '')
              || iff(e.was_robot_assisted, ' (robot-assisted)', '')
          when 'InventoryRestocked' then
              'Put ' || e.units || ' unit(s) from ShipBob shipment '
              || coalesce(e.shipbob_shipment_id, '?')
              || ' back into restock bin ' || coalesce(e.bin_number, '?')
          when 'InventoryAdjusted' then
              case
                  when e.on_hand_change > 0 then 'Found ' || e.on_hand_change || ' unit(s)'
                  when e.on_hand_change < 0 then 'Lost ' || abs(e.on_hand_change) || ' unit(s)'
                  else 'Counted, no difference'
              end
              || coalesce(' in bin ' || e.bin_number, '')
              || coalesce(' -- ' || e.spot_check_reason, '')
          when 'InventoryFacilityUpdated' then
              e.units || ' unit(s) transferred from '
              || coalesce(ff.facility_name, e.from_fulfillment_center_id)
              || ' to ' || coalesce(tf.facility_name, e.to_fulfillment_center_id)
              || iff(e.is_departure, '', ', now waiting to be shelved')
          when 'AttributeUpdated' then
              'Attribute change on ' || e.units || ' unit(s) on shelf '
              || coalesce(e.to_location_id::varchar, '?')
              || ' (stage ' || coalesce(e.to_stage, '?') || '; feed does not say which attribute)'
      end                                                                      as what_happened
    , e.sku
    , e.inventory_id
    , e.units
    , e.on_hand_change
    , e.from_stage
    , e.to_stage
    , coalesce(ff.facility_name, e.from_fulfillment_center_id)                 as from_warehouse
    , coalesce(tf.facility_name, e.to_fulfillment_center_id)                   as to_warehouse
    , e.fulfillment_center_id
    , e.from_location_id
    , e.to_location_id
    , e.bin_number
    , e.shipbob_shipment_id
    , e.wro_id
    , e.wro_box_number
    , coalesce(e.spot_check_reason, e.receiving_issue)                         as reason
    , e.was_robot_assisted
    , e.pick_trip_id
    , e.user_id
    , e.event_category
    , e.is_departure
    , e.inventory_audit_event_id
    , current_timestamp()::timestamp_ntz                                       as _inserted_at
from warehouse_events e
    left join facilities f
        on f.fulfillment_center_id = e.fulfillment_center_id
    left join facilities ff
        on ff.fulfillment_center_id = e.from_fulfillment_center_id
    left join facilities tf
        on tf.fulfillment_center_id = e.to_fulfillment_center_id
