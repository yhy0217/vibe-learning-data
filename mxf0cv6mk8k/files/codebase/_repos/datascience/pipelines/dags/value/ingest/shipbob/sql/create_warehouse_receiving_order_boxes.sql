create table if not exists {{ params.table }} (
    box_id varchar,
    wro_id varchar,
    user_id varchar,
    box_number number,
    box_status varchar,
    tracking_number varchar,
    arrived_date timestamp_ntz,
    counting_started_date timestamp_ntz,
    received_date timestamp_ntz,
    _inserted_at timestamp_ntz
)
