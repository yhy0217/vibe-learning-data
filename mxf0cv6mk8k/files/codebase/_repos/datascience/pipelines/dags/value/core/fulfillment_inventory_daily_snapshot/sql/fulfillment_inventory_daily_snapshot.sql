-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- One row per ShipBob as-of day per slot location: what the slot held that day, as a
-- total quantity plus a pointer into fulfillment_inventory_daily_snapshot_items for the
-- items.
--
-- snapshot_date is the source as-of day (source_snapshot_at::date), not the day the
-- ingest pinged Power BI. Pings that share an as-of are re-reads of the same WMS close,
-- so everything groups on the as-of and never on the raw snapshot_date.
--
-- Rack slots get a row on every as-of day from their first observation, empty or not
-- (items key '-1', quantity 0). Receiving, transfer and restock containers only appear
-- when occupied: retired totes would otherwise accumulate an empty row per day forever.
--
-- The items key is the slot-day itself, md5(snapshot_date|shelf_id), the same value as
-- this row's own key when occupied. The items table derives it from the same natural
-- key; the contract checks every key here has rows there.
--
-- The window below plus the null record must match the operator's fill_condition exactly.

with as_of_days as (
    -- One as-of per day, so the (snapshot_date, slot) key is unique by construction.
    -- The payload as-of is date-only today; if it ever carries a clock, the latest
    -- close of the day wins.
    select
          max(source_snapshot_at)  as source_snapshot_at
        , source_snapshot_at::date as snapshot_date
    from raw_shipbob.shipbob_inventory_daily_snapshot
    where source_snapshot_at::date
        >= dateadd('day', {{ -(params.lookback_days | int(3)) }}, '{{ ds }}'::date)
    group by 2
),

occupancy as (
    -- One row per item per slot per as-of. A same-as-of conflict keeps the largest
    -- quantity so reruns pick the same winner. A zero-quantity row is an empty slot.
    select
          s.source_snapshot_at
        , s.shelf_id
        , s.inventory_id
        , s.quantity::number(38, 0) as quantity
    from raw_shipbob.shipbob_inventory_daily_snapshot s
        join as_of_days d
            on d.source_snapshot_at = s.source_snapshot_at
    -- FIELD TRIP's ShipBob test account, dropped in step with fulfillment_brands.
    where s.user_id <> '391537'
        and s.quantity::number(38, 0) > 0
    qualify row_number() over (
        partition by s.source_snapshot_at, s.shelf_id, s.inventory_id
        order by quantity desc
    ) = 1
),

slot_days as (
    select
          source_snapshot_at
        , shelf_id
        , sum(quantity) as quantity
        , count(1)      as n_items
    from occupancy
    group by 1, 2
),

first_observed as (
    -- The dimension backdates a slot's first version to 1900-01-01. A rack's spine starts
    -- at its first observation instead, so a rack discovered today adds rows only from
    -- today, inside the amend window; backdating would leave every earlier day short.
    select
          shipbob_shelf_id
        , min(first_observed_at) as first_observed_at
    from core_value.fulfillment_slot_locations
    group by 1
),

rack_spine as (
    -- Every rack slot whose version is valid on the as-of day, from the day the rack
    -- was first seen holding stock.
    select
          d.source_snapshot_at
        , d.snapshot_date
        , sl.shipbob_shelf_id
        , sl.fulfillment_slot_location_key
        , sl.fulfillment_center_key
    from as_of_days d
        join core_value.fulfillment_slot_locations sl
            on sl.location_category = 'rack'
            and d.source_snapshot_at >= sl.valid_from
            and d.source_snapshot_at < sl.valid_to
        join first_observed fo
            on fo.shipbob_shelf_id = sl.shipbob_shelf_id
            and d.source_snapshot_at >= fo.first_observed_at
),

occupied as (
    select
          sd.source_snapshot_at
        , sd.source_snapshot_at::date                   as snapshot_date
        , sd.shelf_id                                   as shipbob_shelf_id
        , coalesce(sl.fulfillment_slot_location_key, '-1') as fulfillment_slot_location_key
        , coalesce(sl.fulfillment_center_key, '-1')     as fulfillment_center_key
        , md5(concat_ws('|', to_char(sd.source_snapshot_at::date, 'YYYY-MM-DD'), sd.shelf_id))
                                                        as fulfillment_inventory_daily_snapshot_items_key
        , sd.quantity
        , sd.n_items
    from slot_days sd
        left join core_value.fulfillment_slot_locations sl
            on sl.shipbob_shelf_id = sd.shelf_id
            and sd.source_snapshot_at >= sl.valid_from
            and sd.source_snapshot_at < sl.valid_to
),

slots as (
    select
          snapshot_date
        , shipbob_shelf_id
        , fulfillment_slot_location_key
        , fulfillment_center_key
        , fulfillment_inventory_daily_snapshot_items_key
        , quantity
        , n_items
    from occupied

    union all

    select
          r.snapshot_date
        , r.shipbob_shelf_id
        , r.fulfillment_slot_location_key
        , r.fulfillment_center_key
        , '-1' as fulfillment_inventory_daily_snapshot_items_key
        , 0    as quantity
        , 0    as n_items
    from rack_spine r
        left join occupied o
            on o.source_snapshot_at = r.source_snapshot_at
            and o.shipbob_shelf_id = r.shipbob_shelf_id
    where o.shipbob_shelf_id is null
)

select
      md5(concat_ws('|', to_char(snapshot_date, 'YYYY-MM-DD'), shipbob_shelf_id))
                                                        as fulfillment_inventory_daily_snapshot_key
    , snapshot_date
    , fulfillment_slot_location_key
    , fulfillment_inventory_daily_snapshot_items_key
    , fulfillment_center_key
    , quantity
    , n_items
    , convert_timezone('UTC', current_timestamp())::timestamp_ntz as _inserted_at
from slots

union all

-- Null record; see docs/explanation/key-id-token-conventions.md. Rewritten on every run
-- because the fill_condition names it alongside the date window.
select
      '-1'                                                        as fulfillment_inventory_daily_snapshot_key
    , null                                                        as snapshot_date
    , '-1'                                                        as fulfillment_slot_location_key
    , '-1'                                                        as fulfillment_inventory_daily_snapshot_items_key
    , '-1'                                                        as fulfillment_center_key
    , null                                                        as quantity
    , null                                                        as n_items
    , convert_timezone('UTC', current_timestamp())::timestamp_ntz as _inserted_at
