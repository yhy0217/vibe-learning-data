-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

create table if not exists {{ params.table }} (
    inventory_id varchar,
    user_id varchar,
    name varchar,
    sku varchar,
    barcode varchar,
    is_case boolean,
    is_lot boolean,
    dimension_length float,
    dimension_width float,
    dimension_height float,
    dimension_unit varchar,
    dimensions_validated boolean,
    dimensions_is_locked boolean,
    weight_value float,
    weight_unit varchar,
    variant_is_active boolean,
    variant_is_bundle boolean,
    variant_is_digital boolean,
    hazmat_is_hazmat boolean,
    hazmat_validated boolean,
    _inserted_at timestamp_ntz
)
