-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

create table if not exists {{ params.table }} (
    invoice_id varchar,
    transaction_id varchar,
    raw_payload varchar,
    _inserted_at timestamp_ntz,
    _source_window_start date,
    _source_window_end date
)
