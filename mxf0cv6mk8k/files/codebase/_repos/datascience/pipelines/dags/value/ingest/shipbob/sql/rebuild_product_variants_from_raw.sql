-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

-- RAW_PRODUCTS is rebuilt each run, so it holds exactly this run's snapshot.
-- Plain flatten (no outer): a product with no variants yields no variant rows.
with raw as (
    select
          product_id
        , parse_json(raw_payload) as payload
        , _inserted_at
    from __SCHEMA__.shipbob_raw_products
)
select
      v.value['id']::varchar                                                  as variant_id
    , raw.product_id                                                          as product_id
    , raw.payload['user_id']::varchar                                         as user_id
    , v.value['inventory']['inventory_id']::varchar                           as inventory_id
    , raw.payload['name']::varchar                                            as product_name
    , raw.payload['type']::varchar                                            as product_type
    , try_to_timestamp_ntz(raw.payload['created_on']::varchar)                as product_created_on
    , try_to_timestamp_ntz(raw.payload['updated_on']::varchar)                as product_updated_on
    , v.value['name']::varchar                                                as variant_name
    , v.value['sku']::varchar                                                 as sku
    , v.value['upc']::varchar                                                 as upc
    , v.value['gtin']::varchar                                                as gtin
    , v.value['status']::varchar                                              as status
    , v.value['packaging_requirement']['id']::varchar                         as packaging_requirement_id
    , v.value['packaging_requirement']['name']::varchar                       as packaging_requirement_name
    , v.value['packaging_material_type']['id']::varchar                       as packaging_material_type_id
    , v.value['packaging_material_type']['name']::varchar                     as packaging_material_type_name
    , v.value['dimension']['length']::float                                   as dimension_length
    , v.value['dimension']['width']::float                                    as dimension_width
    , v.value['dimension']['height']::float                                   as dimension_height
    , v.value['dimension']['unit']::varchar                                   as dimension_unit
    , v.value['dimension']['is_locked']::boolean                              as dimension_is_locked
    , v.value['dimension']['source']::varchar                                 as dimension_source
    , v.value['weight']['weight']::float                                      as weight_value
    , v.value['weight']['unit']::varchar                                      as weight_unit
    , v.value['fulfillment_settings']['is_case_pick']::boolean                as fulfillment_is_case_pick
    , v.value['fulfillment_settings']['dangerous_goods']::boolean             as fulfillment_dangerous_goods
    , v.value['fulfillment_settings']['requires_prop65']::boolean             as fulfillment_requires_prop65
    , v.value['fulfillment_settings']['is_bpm_parcel']::boolean               as fulfillment_is_bpm_parcel
    , v.value['fulfillment_settings']['msds_url']::varchar                    as fulfillment_msds_url
    , v.value['fulfillment_settings']['fnsku_label_url']::varchar             as fulfillment_fnsku_label_url
    , v.value['is_digital']::boolean                                          as is_digital
    , v.value['is_image_uploaded']::boolean                                   as is_image_uploaded
    , v.value['lot_information']['is_lot']::boolean                           as lot_is_lot
    , v.value['lot_information']['minimum_shelf_life_days']::number           as lot_minimum_shelf_life_days
    , v.value['inventory']['on_hand_qty']::number                             as inventory_on_hand_qty
    , try_to_timestamp_ntz(v.value['created_on']::varchar)                    as created_on
    , try_to_timestamp_ntz(v.value['updated_on']::varchar)                    as updated_on
    , nullif(to_json(v.value['additional_hazmat_attributes']), 'null')        as additional_hazmat_attributes_json
    , nullif(to_json(v.value['allergen_information']), 'null')                as allergen_information_json
    , nullif(to_json(v.value['associated_bundles']), 'null')                  as associated_bundles_json
    , nullif(to_json(v.value['barcodes']), 'null')                            as barcodes_json
    , nullif(to_json(v.value['bundle_definition']), 'null')                   as bundle_definition_json
    , nullif(to_json(v.value['channel_metadata']), 'null')                    as channel_metadata_json
    , nullif(to_json(v.value['customs']), 'null')                             as customs_json
    , nullif(to_json(v.value['merge_children']), 'null')                      as merge_children_json
    , nullif(to_json(raw.payload['taxonomy']), 'null')                        as product_taxonomy_json
    , nullif(to_json(v.value['return_preferences']), 'null')                  as return_preferences_json
    , nullif(to_json(v.value['reviews_pending']), 'null')                     as reviews_pending_json
    , nullif(to_json(v.value['fulfillment_settings']['serial_scan']), 'null') as serial_scan_json
    , raw._inserted_at
from raw
    join lateral flatten(input => raw.payload['variants']) v
