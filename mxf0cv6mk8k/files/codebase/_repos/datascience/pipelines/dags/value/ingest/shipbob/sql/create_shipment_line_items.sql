create table if not exists {{ params.table }} (
    shipment_id varchar,
    product_id varchar,
    order_id varchar,
    user_id varchar,
    sku varchar,
    product_name varchar,
    reference_id varchar,
    quantity number,
    quantity_committed number,
    n_inventory_items number,
    inventory_items_json varchar,
    _inserted_at timestamp_ntz
)
