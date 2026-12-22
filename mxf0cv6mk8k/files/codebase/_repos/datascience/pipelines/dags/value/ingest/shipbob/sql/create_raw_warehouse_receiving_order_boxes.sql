create table if not exists {{ params.table }} (
    user_id varchar,
    wro_id varchar,
    box_id varchar,
    raw_payload varchar,
    _inserted_at timestamp_ntz
)
