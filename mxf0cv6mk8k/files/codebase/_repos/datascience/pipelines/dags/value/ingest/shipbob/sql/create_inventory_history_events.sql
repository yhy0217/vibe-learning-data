-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

create table if not exists {{ params.table }} (
    inventory_audit_event_id varchar,
    user_id varchar,
    event_at timestamp_ntz,
    event_category varchar,
    inventory_id varchar,
    sku varchar,
    shipbob_shipment_id varchar,
    primary_reference_type varchar,
    primary_reference_value varchar,
    from_fulfillment_center_id varchar,
    from_location_id varchar,
    from_operational_stage varchar,
    from_inventory_status varchar,
    from_quantity_change number,
    from_committed_quantity_change number,
    from_lot_number varchar,
    from_expiration_date date,
    to_fulfillment_center_id varchar,
    to_location_id varchar,
    to_operational_stage varchar,
    to_inventory_status varchar,
    to_quantity_change number,
    to_committed_quantity_change number,
    to_lot_number varchar,
    to_expiration_date date,
    bin_number varchar,
    pick_trip_id varchar,
    was_robot_assisted boolean,
    spot_check_reason varchar,
    additional_reference_json varchar,
    _inserted_at timestamp_ntz
)
