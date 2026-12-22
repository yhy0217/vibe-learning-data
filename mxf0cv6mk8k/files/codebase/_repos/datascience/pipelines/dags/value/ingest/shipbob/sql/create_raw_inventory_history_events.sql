-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

create table if not exists {{ params.table }} (
    user_id varchar,
    inventory_audit_event_id varchar,
    raw_payload varchar,
    _inserted_at timestamp_ntz
)
