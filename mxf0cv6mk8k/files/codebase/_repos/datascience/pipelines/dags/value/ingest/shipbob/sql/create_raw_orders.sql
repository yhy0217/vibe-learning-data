create table if not exists {{ params.table }} (
    user_id varchar,
    order_id varchar,
    raw_payload varchar,
    _inserted_at timestamp_ntz
)
