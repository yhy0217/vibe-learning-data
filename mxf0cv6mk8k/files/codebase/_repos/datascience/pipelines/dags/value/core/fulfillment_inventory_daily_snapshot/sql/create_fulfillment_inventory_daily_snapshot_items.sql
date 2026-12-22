-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment
create table if not exists {{ params.table }} (
    fulfillment_inventory_daily_snapshot_items_key varchar,
    snapshot_date date,
    fulfillment_inventory_item_key varchar,
    shipbob_inventory_id varchar,
    quantity number(38,0),
    quantity_share number(18,8),
    _inserted_at timestamp_ntz
)
