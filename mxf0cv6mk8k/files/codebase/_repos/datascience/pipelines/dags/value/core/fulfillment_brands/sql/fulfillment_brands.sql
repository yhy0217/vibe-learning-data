-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

-- One row per ShipBob brand that has sent inventory into ShipBob for Fulfilled by
-- Faire, keyed on an md5 of ShipBob's id for that brand (`user_id` in the ShipBob
-- tables).
--
-- ShipBob numbers brands in its own namespace, unrelated to Faire's, so this table is
-- the translation between the two. Each side appears once: one Faire brand per ShipBob
-- brand, and one ShipBob brand per Faire brand.
--
-- Where that gets murky: a ShipBob brand can match more than one Faire brand record.
-- 394296 matches both "Botanopia" and "Botanopia USA", and the tiebreak below keeps
-- whichever of the two WRO data recognizes -- so the row names one real brand, but
-- inventory belonging to the other resolves to it too.
--
-- Which Faire brand a ShipBob brand is comes from the Faire product its items belong to
-- -- a product option token (po_*) on its SKUs, or the backend's vendor match -- never
-- from the ShipBob id: that id collides with canonical.brands.id on every row but lands
-- on an unrelated brand.
--
-- Three sources, in priority order when a brand appears in more than one:
--   1. wro_resolved: the WRO `sku`, which is already a bare token.
--   2. inventory_resolved: for brands with inventory but no WRO row, the brand's own
--      inventory item SKUs -- same regex
--      value_core_fulfillment_inventory_items uses, since those SKUs aren't
--      always a bare token.
--   3. vendor_match_resolved: for brands whose SKUs carry no po_* token at all, the
--      product on the backend's vendor match for each item. Prepack items are the case
--      this exists for: their SKU is `pack-<vendor match token>` and the match names a
--      product (product_token) rather than a single option.
with wro_resolved as (
    -- `distinct` is load-bearing: the items table is one row per WRO per inventory item.
    select distinct
          1 as source_priority
        , wro.user_id as shipbob_brand_id
        , b.token as brand_token
        , po.brand_id as faire_brand_id
        , b.name as brand_name
    from raw_shipbob.shipbob_warehouse_receiving_order_items wro
    join canonical.product_options po
        on po.token = wro.sku
    join canonical.brands b
        on b.id = po.brand_id
)

, inventory_resolved as (
    select distinct
          2 as source_priority
        , i.user_id as shipbob_brand_id
        , b.token as brand_token
        , po.brand_id as faire_brand_id
        , b.name as brand_name
    from raw_shipbob.shipbob_inventory i
    join canonical.product_options po
        on po.token = regexp_substr(i.sku, 'po_[a-zA-Z0-9]+')
    join canonical.brands b
        on b.id = po.brand_id
)

, vendor_match_resolved as (
    select distinct
          3 as source_priority
        , i.user_id as shipbob_brand_id
        , b.token as brand_token
        , p.brand_id as faire_brand_id
        , b.name as brand_name
    from raw_shipbob.shipbob_inventory i
    join shipping.fulfillment_product_vendor_matches vm
        on vm.vendor_inventory_id = i.inventory_id
        and vm.fulfillment_vendor = 'SHIPBOB'
        and not vm.is_deleted
    join canonical.products p
        on p.token = vm.product_token
    join canonical.brands b
        on b.id = p.brand_id
)

select
      md5(shipbob_brand_id) as fulfillment_brand_key
    , shipbob_brand_id
    , brand_token
    , faire_brand_id
    , brand_name
    , current_timestamp()::timestamp_ntz as _inserted_at
from (
    select * from wro_resolved
    union all
    select * from inventory_resolved
    union all
    select * from vendor_match_resolved
)
-- FIELD TRIP's ShipBob test brand, the second of two ShipBob brands it holds. It has
-- no receiving orders and has never held physical inventory; its SKUs are test
-- fixtures plus a soft-deleted copy of a real item from FIELD TRIP's live brand
-- 414989, which is the only reason it maps to a Faire brand at all. Filtered after the
-- union so one comparison covers every source.
where shipbob_brand_id <> '391537'
qualify row_number() over (
    partition by shipbob_brand_id order by source_priority, brand_token
) = 1

union all

-- Null record; see docs/explanation/key-id-token-conventions.md.
select
      '-1'                               as fulfillment_brand_key
    , null                               as shipbob_brand_id
    , null                               as brand_token
    , null                               as faire_brand_id
    , null                               as brand_name
    , current_timestamp()::timestamp_ntz as _inserted_at
