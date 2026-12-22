-- One row per inbound shipment of inventory into a fulfillment center for Fulfilled by
-- Faire.
--
-- ShipBob calls these warehouse receiving orders; the backend calls them inbound
-- shipments. Column names follow the backend so the eventual swap to
-- `shipping.fulfillment_inbound_shipments` (join: its `external_id` = `shipbob_wro_id`)
-- is a source change only. That table is not backfilled yet. Columns it will supply --
-- `status`, `receiving_started_at`, `original_inbound_shipment_key` -- are omitted rather
-- than approximated from ShipBob, under the alias `fis` they will use.

with item_totals as (
    select
        user_id
      , wro_id
      , sum(expected_quantity) as expected_quantity
      , sum(received_quantity) as received_quantity
      , sum(stowed_quantity)   as stowed_quantity
      , count(*)               as distinct_sku_count
    from raw_shipbob.shipbob_warehouse_receiving_order_items
    group by 1, 2
),

status_times as (
    -- A shipment ShipBob reopens is completed again, so `completed_at` is the last
    -- completion, while arrival is the first time any of it reached the hub.
    select
        user_id
      , wro_id
      , min(iff(status in ('Arrived At Hub', 'Partially Arrived At Hub'), status_at, null))
            as first_arrived_at
      , max(iff(status = 'Completed', status_at, null)) as completed_at
      , max(iff(status = 'Cancelled', status_at, null)) as cancelled_at
    from raw_shipbob.shipbob_warehouse_receiving_order_status_history
    group by 1, 2
),

inbound_shipments as (
    select
        o.wro_id
      , o.user_id
      , o.fc_id
      , o.status
      , o.package_type
      , o.box_packaging_type
      , o.expected_arrival_date::date as expected_arrival_date
      , nullif(o.purchase_order_number, '') as purchase_order_number
      , o.insert_date
      , st.first_arrived_at
      , st.completed_at
      , st.cancelled_at
    from raw_shipbob.shipbob_warehouse_receiving_orders o
        left join status_times st
            on st.user_id = o.user_id
            and st.wro_id = o.wro_id
    -- ShipBob's own test shipment, issued to two accounts, so it would break uniqueness
    -- on wro_id whenever both come back.
    where o.wro_id <> '840130'
)

select
    md5(sis.wro_id)                             as fulfillment_inbound_shipment_key
    -- Reserved for the backend token; nothing populates it until the cutover.
  , null::varchar                               as fulfillment_inbound_shipment_token
  , sis.wro_id                                  as shipbob_wro_id
    -- '-1' sentinel, never null, per docs/explanation/key-id-token-conventions.md.
  , coalesce(fb.fulfillment_brand_key, '-1')    as fulfillment_brand_key
  , coalesce(fc.fulfillment_center_key, '-1')   as fulfillment_center_key
  , sis.purchase_order_number                   as purchase_order_number
    -- ShipBob's vocabulary, under the backend's column names. Its `Completed` cannot be
    -- split into the backend's two discrepancy variants without comparing received to
    -- expected quantities, so `status` waits for the backend rather than being mapped.
  , sis.status                                  as vendor_status
  , sis.package_type                            as order_package_type
  , sis.box_packaging_type                      as packaging_strategy
  , it.distinct_sku_count                       as distinct_sku_count
  , it.expected_quantity                        as expected_quantity
  , it.received_quantity                        as received_quantity
  , it.stowed_quantity                          as stowed_quantity
  , sis.expected_arrival_date                   as expected_arrival_date
  , sis.insert_date                             as submitted_at
  , sis.first_arrived_at                        as arrived_at
  , sis.completed_at                            as completed_at
  , sis.cancelled_at                            as cancelled_at
    -- TODO: has_breached_sla. The SLA is that >95% of a shipment's boxes are stowed
    -- within 3 business days, with the clock starting at
    -- `min(arrival time, delivery timestamp + 1 business day)`.
    --
    -- Two pieces are missing. The delivery timestamp is a carrier event that neither
    -- ShipBob nor the backend exposes -- `fulfillment_inbound_shipment_containers` has
    -- `carrier` and `tracking_code` but no `delivered_at`. And stow times are per box,
    -- so the measure needs container grain (`stowed_at` there, or
    -- `shipbob_warehouse_receiving_order_boxes`) rather than this table's shipment grain.
    -- , ...                                       as has_breached_sla
  , current_timestamp()::timestamp_ntz          as _inserted_at
from inbound_shipments sis
    join item_totals it
        on it.user_id = sis.user_id
        and it.wro_id = sis.wro_id
    left join core_value.fulfillment_brands fb
        on fb.shipbob_brand_id = sis.user_id
    left join core_value.fulfillment_centers fc
        on fc.shipbob_fc_id = sis.fc_id

union all

-- Null record; see docs/explanation/key-id-token-conventions.md.
select
    '-1'                                        as fulfillment_inbound_shipment_key
  , null                                        as fulfillment_inbound_shipment_token
  , null                                        as shipbob_wro_id
  , '-1'                                        as fulfillment_brand_key
  , '-1'                                        as fulfillment_center_key
  , null                                        as purchase_order_number
  , null                                        as vendor_status
  , null                                        as order_package_type
  , null                                        as packaging_strategy
  , null                                        as distinct_sku_count
  , null                                        as expected_quantity
  , null                                        as received_quantity
  , null                                        as stowed_quantity
  , null                                        as expected_arrival_date
  , null                                        as submitted_at
  , null                                        as arrived_at
  , null                                        as completed_at
  , null                                        as cancelled_at
  , current_timestamp()::timestamp_ntz          as _inserted_at
