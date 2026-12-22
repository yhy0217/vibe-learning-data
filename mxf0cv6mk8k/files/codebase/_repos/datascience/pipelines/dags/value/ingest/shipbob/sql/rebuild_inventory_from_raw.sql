-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

-- RAW_INVENTORY is rebuilt each run, so it holds exactly this run's snapshot.
with raw as (
    select
          inventory_id
        , parse_json(raw_payload) as payload
        , _inserted_at
    from __SCHEMA__.shipbob_raw_inventory
)
select
      inventory_id
    , payload['user_id']::varchar                        as user_id
    , payload['name']::varchar                           as name
    , payload['sku']::varchar                            as sku
    , payload['barcode']::varchar                        as barcode
    , payload['is_case']::boolean                        as is_case
    , payload['is_lot']::boolean                         as is_lot
    , payload['dimensions']['length']::float             as dimension_length
    , payload['dimensions']['width']::float              as dimension_width
    , payload['dimensions']['height']::float             as dimension_height
    , payload['dimensions']['unit']::varchar             as dimension_unit
    , payload['dimensions']['validated']::boolean        as dimensions_validated
    , payload['dimensions']['is_locked']::boolean        as dimensions_is_locked
    , payload['weight']['value']::float                  as weight_value
    , payload['weight']['unit']::varchar                 as weight_unit
    , payload['variant']['is_active']::boolean           as variant_is_active
    , payload['variant']['is_bundle']::boolean           as variant_is_bundle
    , payload['variant']['is_digital']::boolean          as variant_is_digital
    , payload['variant']['hazmat']['is_hazmat']::boolean as hazmat_is_hazmat
    , payload['variant']['hazmat']['validated']::boolean as hazmat_validated
    , _inserted_at
from raw
