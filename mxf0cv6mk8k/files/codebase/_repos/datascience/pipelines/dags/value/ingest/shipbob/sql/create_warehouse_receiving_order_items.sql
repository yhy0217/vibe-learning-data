create table if not exists {{ params.table }} (
    wro_id varchar,
    inventory_id varchar,
    user_id varchar,
    sku varchar,
    expected_quantity number,
    received_quantity number,
    stowed_quantity number,
    _inserted_at timestamp_ntz
)
