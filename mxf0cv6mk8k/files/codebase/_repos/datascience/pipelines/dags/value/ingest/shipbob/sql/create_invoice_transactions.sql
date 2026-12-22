-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

create table if not exists {{ params.table }} (
    invoice_id varchar,
    transaction_id varchar,
    amount float,
    charge_date date,
    charge_start_date date,
    charge_end_date date,
    currency_code varchar,
    transaction_type varchar,
    transaction_sub_type varchar,
    transaction_fee varchar,
    reference_id varchar,
    reference_type varchar,
    fulfillment_center varchar,
    invoiced_status boolean,
    invoice_date date,
    invoice_type varchar,
    master_order_id varchar,
    store_order_id varchar,
    order_type varchar,
    sales_channel varchar,
    po_id varchar,
    additional_details_json varchar,
    taxes_json varchar,
    _inserted_at timestamp_ntz
)
