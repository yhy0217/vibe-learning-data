create table if not exists {{ params.table }} (
    wro_id varchar,
    user_id varchar,
    status varchar,
    status_at timestamp_ntz,
    status_id varchar,
    _inserted_at timestamp_ntz
)
