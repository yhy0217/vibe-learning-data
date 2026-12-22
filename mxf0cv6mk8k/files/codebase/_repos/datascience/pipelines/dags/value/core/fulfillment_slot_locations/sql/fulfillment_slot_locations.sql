-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- Type 2 dimension of ShipBob slot locations, one row per location version.
--
-- Only locations that have ever held stock are here. The source lists where inventory
-- sits, so a location that has never held any never appears.
--
-- Versions are re-derived from the full occupancy history on every run, so this table
-- only knows what raw_shipbob retains.
--
-- A version opens when fulfillment center, bin_number, or slot_type differs from the
-- location's previous observation. An absence is an empty bin, not a retirement, so it
-- neither closes nor opens a version.
with occupancy as (
    -- Pings sharing a source_snapshot_at re-read the same WMS close, so grouping on it
    -- dedupes them. A same-as-of conflict keeps the attribute set with most rows, then
    -- the lowest values, so reruns pick the same winner.
    select
          shelf_id              as shipbob_shelf_id
        , source_snapshot_at    as observed_at
        , fulfillment_center_id
        , bin_number
        , package_type          as slot_type
        , count(1)              as n_rows
    from raw_shipbob.shipbob_inventory_daily_snapshot
    group by 1, 2, 3, 4, 5
    qualify row_number() over (
        partition by shipbob_shelf_id, observed_at
        order by n_rows desc, fulfillment_center_id, bin_number, slot_type
    ) = 1
)

, changes as (
    select
          shipbob_shelf_id
        , observed_at
        , fulfillment_center_id
        , bin_number
        , slot_type
        , conditional_true_event(
              hash(fulfillment_center_id, bin_number, slot_type)
              is distinct from lag(hash(fulfillment_center_id, bin_number, slot_type)) over (
                  partition by shipbob_shelf_id
                  order by observed_at
              )
          ) over (
              partition by shipbob_shelf_id
              order by observed_at
          )                     as version_no
    from occupancy
)

, versions as (
    -- A location's first version is backdated to 1900-01-01 so facts dated before the
    -- first snapshot still resolve to it. Later versions open when first observed.
    select
          *
        , iff(
              lag(first_observed_at) over (partition by shipbob_shelf_id order by first_observed_at) is null
            , '1900-01-01'::timestamp_ntz
            , first_observed_at
          )                                 as valid_from
        , lead(first_observed_at) over (partition by shipbob_shelf_id order by first_observed_at)
                                            as next_first_observed_at
    from (
        select
              shipbob_shelf_id
            , version_no
            , min(observed_at)                  as first_observed_at
            , max(observed_at)                  as last_observed_at
            , any_value(fulfillment_center_id)  as fulfillment_center_id
            , any_value(bin_number)             as bin_number
            , any_value(slot_type)              as slot_type
        from changes
        group by 1, 2
    )
)

, rack_address as (
    -- P-01-A-{aisle}-{level}-{num}. Each bay reserves 30 labels from 1001; odd num is
    -- the west side, even the east, stepping by 2 per slot. See "How a bin number is
    -- read" in the Warehouse simulator design doc.
    select
          bin_number
        , aisle
        , level
        , side
        , bay
        , ((num - (1001 + 30 * (bay - 1) + iff(side = 'Even', 1, 0))) / 2)::int as slot
    from (
        select
              bin_number
            , split_part(bin_number, '-', 4)::int           as aisle
            , split_part(bin_number, '-', 5)                as level
            , split_part(bin_number, '-', 6)::int           as num
            , iff(mod(num, 2) = 1, 'Odd', 'Even')           as side
            , (floor((num - 1001) / 30) + 1)::int           as bay
        from (
            select distinct bin_number
            from versions
        )
        where regexp_like(bin_number, '^P-01-A-[0-9]+-[A-Z]-[0-9]+$')
    )
)

select
      md5(
          concat_ws(
              '|'
            , v.shipbob_shelf_id
            , to_char(v.valid_from, 'YYYY-MM-DD HH24:MI:SS.FF9')
          )
      )                                             as fulfillment_slot_location_key
    , v.shipbob_shelf_id
    , v.bin_number
    , coalesce(fc.fulfillment_center_key, '-1')     as fulfillment_center_key
    , v.fulfillment_center_id                       as shipbob_fc_id
    , v.slot_type
    -- Rate card cost_item under the storage category. ShipBob reports 'N/A' for
    -- non-storage locations such as packing stations, which bill nothing; any other
    -- new slot_type lands null and fails the contract.
    , case v.slot_type
          when 'Bin'        then 'bin'
          when 'Shelf'      then 'shelf'
          when 'ShoeShelf'  then 'shelf'
          when 'HalfPallet' then 'pallet'
          when 'Pallette'   then 'pallet'
      end                                           as storage_cost_item
    , case
          when r.bin_number is not null                   then 'rack'
          when startswith(v.bin_number, 'packing-station-') then 'packing'
          when startswith(v.bin_number, 'RCV_')           then 'receiving'
          when startswith(v.bin_number, 'BINTRANSFER_')
            or startswith(v.bin_number, 'I-')             then 'transfer'
          when startswith(v.bin_number, 'RESTOCK_')
            or startswith(v.bin_number, 'RST-')           then 'restock'
          else 'other'
      end                                           as location_category
    , r.aisle
    , r.level
    , r.side
    , r.bay
    , r.slot
    , iff(r.bin_number is not null, concat_ws('|', r.aisle, r.side, r.bay), null)
                                                    as construction_cell
    , v.valid_from
    , coalesce(v.next_first_observed_at, '2099-12-31'::timestamp_ntz) as valid_to
    , v.next_first_observed_at is null              as is_current
    , v.first_observed_at
    , v.last_observed_at
    , convert_timezone('UTC', current_timestamp())::timestamp_ntz as _inserted_at
from versions v
    left join rack_address r
        on r.bin_number = v.bin_number
    -- On the natural id: only fulfillment_centers computes its key.
    left join core_value.fulfillment_centers fc
        on fc.shipbob_fc_id = v.fulfillment_center_id

union all

-- Null record; see docs/explanation/key-id-token-conventions.md.
select
      '-1'                                          as fulfillment_slot_location_key
    , null                                          as shipbob_shelf_id
    , null                                          as bin_number
    , '-1'                                          as fulfillment_center_key
    , null                                          as shipbob_fc_id
    , null                                          as slot_type
    , null                                          as storage_cost_item
    , null                                          as location_category
    , null                                          as aisle
    , null                                          as level
    , null                                          as side
    , null                                          as bay
    , null                                          as slot
    , null                                          as construction_cell
    , null                                          as valid_from
    , null                                          as valid_to
    , null                                          as is_current
    , null                                          as first_observed_at
    , null                                          as last_observed_at
    , convert_timezone('UTC', current_timestamp())::timestamp_ntz as _inserted_at
