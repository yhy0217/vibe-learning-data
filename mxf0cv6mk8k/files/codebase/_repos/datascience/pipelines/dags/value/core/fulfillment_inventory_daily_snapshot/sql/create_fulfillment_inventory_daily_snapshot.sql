-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment
create table if not exists {{ params.table }} (
    fulfillment_inventory_daily_snapshot_key varchar,
    snapshot_date date,
    fulfillment_slot_location_key varchar,
    fulfillment_inventory_daily_snapshot_items_key varchar,
    fulfillment_center_key varchar,
    quantity number(38,0),
    n_items number(38,0),
    _inserted_at timestamp_ntz
)
