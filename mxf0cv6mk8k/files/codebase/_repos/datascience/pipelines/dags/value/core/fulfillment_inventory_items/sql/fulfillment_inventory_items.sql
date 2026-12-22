-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

with backend_measurements as (
    -- An unmapped unit lands null; fulfillment_inventory_items__backend_units_known alerts on it.
    select
          id
        , case distance_unit
              when 'INCHES' then 1
              when 'CENTIMETERS' then 1 / 2.54::float
          end as inches_per_unit
        , case mass_unit
              when 'OUNCES' then 1
              when 'POUNDS' then 16
              when 'KILOGRAMS' then 35.27396
              when 'GRAMS' then 1 / 28.34952::float
          end as ounces_per_unit
        , iff(length > 0, length * inches_per_unit, null) as length_in
        , iff(width > 0, width * inches_per_unit, null)   as width_in
        , iff(height > 0, height * inches_per_unit, null) as height_in
        , iff(weight > 0, weight * ounces_per_unit, null) as weight_oz
        , updated_at::timestamp_ntz                       as updated_at
    from production.physical_measurements
),
inventory_with_token as (
    -- Non-deleted SHIPBOB matches are 1:1 with vendor_inventory_id, so no fan-out.
    -- Vendor match is authoritative; the SKU regex recovers options the backend never matched.
    select
          i.inventory_id
        , i.user_id
        , i.sku
        , coalesce(
              vm.product_option_token
            , regexp_substr(i.sku, 'po_[a-zA-Z0-9]+')
          ) as product_option_token
        , i.dimension_length
        , i.dimension_width
        , i.dimension_height
        , i.weight_value
        , i.dimensions_validated
        , i.is_case
        , i.is_lot
        , i.variant_is_active
        , i.variant_is_bundle
        , i.variant_is_digital
        , i.hazmat_is_hazmat
        , i.hazmat_validated
    from raw_shipbob.shipbob_inventory i
        left join shipping.fulfillment_product_vendor_matches vm
            on vm.vendor_inventory_id = i.inventory_id
                and vm.fulfillment_vendor = 'SHIPBOB'
                and not vm.is_deleted
                and vm.product_option_token is not null
    -- FIELD TRIP's ShipBob test brand, dropped rather than left to fall through to the
    -- '-1' sentinel: these are test fixtures, not items whose brand failed to resolve.
    -- Kept in sync with the same filter in value_core_fulfillment_brands.
    where i.user_id <> '391537'
)

select
      md5(i.inventory_id)                                as fulfillment_inventory_item_key
    , i.inventory_id                                     as shipbob_inventory_id
    , i.sku
    , i.product_option_token
    -- '-1' sentinel, never null, per docs/explanation/key-id-token-conventions.md.
    , coalesce(b.fulfillment_brand_key, '-1')            as fulfillment_brand_key
    , i.dimension_length                                 as fai_length_in
    , i.dimension_width                                  as fai_width_in
    , i.dimension_height                                 as fai_height_in
    , i.weight_value                                     as fai_weight_oz
    , i.dimensions_validated                             as is_dimension_validated
    , pv.dimension_source
    -- For vendor-matched live options in sync-on brands, the backend has overwritten the
    -- brand's case value with the ShipBob scan, so brand_case_* matches fai_* there when
    -- is_dimension_validated is true; elsewhere it stays brand-entered.
    , cm.length_in                                       as brand_case_length_in
    , cm.width_in                                        as brand_case_width_in
    , cm.height_in                                       as brand_case_height_in
    , cm.weight_oz                                       as brand_case_weight_oz
    , cm.updated_at                                      as brand_case_updated_at
    , um.length_in                                       as brand_unit_length_in
    , um.width_in                                        as brand_unit_width_in
    , um.height_in                                       as brand_unit_height_in
    , um.weight_oz                                       as brand_unit_weight_oz
    , um.updated_at                                      as brand_unit_updated_at
    -- Case on the id, not the name: shipbob_product_variants spells id 8 two
    -- ways ('ships in its own container' / 'Ship In Own Container'); casing
    -- on the id collapses both into one output value.
    , case pv.packaging_material_type_id
          when '1' then 'Box'
          when '2' then 'Bubble Mailer'
          when '3' then 'Poly Mailer'
          when '6' then 'Custom Box'
          when '8' then 'Ship In Own Container'
      end as packaging_material_type
    , coalesce(pv.packaging_requirement_id = '2', false) as is_fragile
    , coalesce(pv.packaging_requirement_id = '3', false) as is_foldable
    , coalesce(pv.packaging_requirement_id = '8', false) as is_packaging_material
    , coalesce(pv.packaging_requirement_id = '9', false) as is_shipped_in_own_container
    , i.is_case
    , i.is_lot
    -- Source contract does not guarantee these not_null unlike is_case/is_lot;
    -- coalesce to false to match the not_null:true this table's contract promises.
    , coalesce(i.variant_is_active, false)               as is_variant_active
    , coalesce(i.variant_is_bundle, false)               as is_variant_bundle
    , coalesce(i.variant_is_digital, false)              as is_variant_digital
    , coalesce(i.hazmat_is_hazmat, false)                as is_hazmat
    , coalesce(i.hazmat_validated, false)                as is_hazmat_validated
    , convert_timezone('UTC', current_timestamp())::timestamp_ntz
                                                         as _inserted_at
from inventory_with_token i
    left join raw_shipbob.shipbob_product_variants pv
        on pv.inventory_id = i.inventory_id
    -- fulfillment_brands is one row per shipbob_brand_id (= this row's user_id), so this
    -- join can never fan out fulfillment_inventory_item_key.
    left join core_value.fulfillment_brands b
        on b.shipbob_brand_id = i.user_id
    left join production.product_options po
        on po.token = i.product_option_token
    left join backend_measurements cm
        on cm.id = po.case_measurements_id
    left join backend_measurements um
        on um.id = po.physical_measurements_id

union all

-- Null record; see docs/explanation/key-id-token-conventions.md.
select
      '-1'                               as fulfillment_inventory_item_key
    , null                               as shipbob_inventory_id
    , null                               as sku
    , null                               as product_option_token
    , '-1'                               as fulfillment_brand_key
    , null                               as fai_length_in
    , null                               as fai_width_in
    , null                               as fai_height_in
    , null                               as fai_weight_oz
    , null                               as is_dimension_validated
    , null                               as dimension_source
    , null                               as brand_case_length_in
    , null                               as brand_case_width_in
    , null                               as brand_case_height_in
    , null                               as brand_case_weight_oz
    , null                               as brand_case_updated_at
    , null                               as brand_unit_length_in
    , null                               as brand_unit_width_in
    , null                               as brand_unit_height_in
    , null                               as brand_unit_weight_oz
    , null                               as brand_unit_updated_at
    , null                               as packaging_material_type
    , null                               as is_fragile
    , null                               as is_foldable
    , null                               as is_packaging_material
    , null                               as is_shipped_in_own_container
    , null                               as is_case
    , null                               as is_lot
    , null                               as is_variant_active
    , null                               as is_variant_bundle
    , null                               as is_variant_digital
    , null                               as is_hazmat
    , null                               as is_hazmat_validated
    , convert_timezone('UTC', current_timestamp())::timestamp_ntz
                                         as _inserted_at
