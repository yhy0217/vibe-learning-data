create table if not exists {{ params.table }} (
    box_id varchar,
    box_item_index number,
    inventory_id varchar,
    wro_id varchar,
    user_id varchar,
    lot_number varchar,
    lot_date timestamp_ntz,
    quantity number,
    received_quantity number,
    stowed_quantity number,
    _inserted_at timestamp_ntz
)
