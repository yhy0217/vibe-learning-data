-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- The items in a slot on an as-of day: one row per slot-day per inventory item, the
-- detail under fulfillment_inventory_daily_snapshot. The items key is one slot-day, so
-- it repeats here for a slot holding several items and is unique on the fact; the pair
-- with SHIPBOB_INVENTORY_ID is unique here. Rows belong to exactly one slot-day, so this
-- table aggregates on its own.
--
-- The window below plus the null record must match the operator's fill_condition
-- exactly, and the as-of and dedupe rules must stay identical to the fact's.

with as_of_days as (
    -- One as-of per day, the latest close wins. Same rule as the fact.
    select
          max(source_snapshot_at)  as source_snapshot_at
        , source_snapshot_at::date as snapshot_date
    from raw_shipbob.shipbob_inventory_daily_snapshot
    where source_snapshot_at::date
        >= dateadd('day', {{ -(params.lookback_days | int(3)) }}, '{{ ds }}'::date)
    group by 2
),

occupancy as (
    -- Same dedupe as the fact: a same-as-of conflict keeps the largest quantity, a
    -- zero-quantity row is an empty slot.
    select
          d.snapshot_date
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
        order by s.quantity::number(38, 0) desc
    ) = 1
)

select
      md5(concat_ws('|', to_char(o.snapshot_date, 'YYYY-MM-DD'), o.shelf_id))
                                                        as fulfillment_inventory_daily_snapshot_items_key
    , o.snapshot_date
    -- Foreign key from the owning table, never recomputed; '-1' when unresolved. Brand
    -- lives on fulfillment_inventory_items, not here.
    , coalesce(ii.fulfillment_inventory_item_key, '-1')          as fulfillment_inventory_item_key
    , o.inventory_id                                             as shipbob_inventory_id
    , o.quantity
    -- Numerator cast first: integer / integer only carries six decimals in Snowflake.
    , (o.quantity::number(18, 8) / sum(o.quantity) over (partition by o.snapshot_date, o.shelf_id))::number(18, 8)
                                                        as quantity_share
    , convert_timezone('UTC', current_timestamp())::timestamp_ntz as _inserted_at
from occupancy o
    left join core_value.fulfillment_inventory_items ii
        on ii.shipbob_inventory_id = o.inventory_id

union all

-- Null record; see docs/explanation/key-id-token-conventions.md. Rewritten on every run
-- because the fill_condition names it alongside the date window.
select
      '-1'                                                        as fulfillment_inventory_daily_snapshot_items_key
    , null                                                        as snapshot_date
    , '-1'                                                        as fulfillment_inventory_item_key
    , null                                                        as shipbob_inventory_id
    , null                                                        as quantity
    , null                                                        as quantity_share
    , convert_timezone('UTC', current_timestamp())::timestamp_ntz as _inserted_at
