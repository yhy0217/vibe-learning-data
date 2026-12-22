-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

create table if not exists {{ params.table }} (
    invoice_id varchar,
    invoice_date date,
    invoice_type varchar,
    amount float,
    currency_code varchar,
    running_balance float,
    _inserted_at timestamp_ntz
)
