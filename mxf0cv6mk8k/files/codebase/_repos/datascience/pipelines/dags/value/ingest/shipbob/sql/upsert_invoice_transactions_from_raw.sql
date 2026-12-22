-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

with raw as (
    select
          invoice_id
        , transaction_id
        , parse_json(raw_payload) as payload
        , _inserted_at
    from __SCHEMA__.shipbob_raw_invoice_transactions
    where _inserted_at = '{{ ts }}'::timestamp_ntz
)
select
      invoice_id
    , transaction_id
    , payload['amount']::float                           as amount
    , try_to_date(payload['charge_date']::varchar)       as charge_date
    , try_to_date(payload['charge_start_date']::varchar) as charge_start_date
    , try_to_date(payload['charge_end_date']::varchar)   as charge_end_date
    , coalesce(payload['currency_code']::varchar, '')    as currency_code
    , coalesce(payload['transaction_type']::varchar, '') as transaction_type
    , payload['transaction_sub_type']::varchar           as transaction_sub_type
    , payload['transaction_fee']::varchar                as transaction_fee
    , case
          when nullif(trim(payload['reference_id']::varchar), '') is null then ''
          when trim(payload['reference_id']::varchar) in ('0', 'None') then ''
          else trim(payload['reference_id']::varchar)
      end as reference_id
    , payload['reference_type']::varchar                     as reference_type
    , payload['fulfillment_center']::varchar                 as fulfillment_center
    , payload['invoiced_status']::boolean                    as invoiced_status
    , try_to_date(payload['invoice_date']::varchar)          as invoice_date
    , payload['invoice_type']::varchar                       as invoice_type
    , payload['master_order_id']::varchar                    as master_order_id
    , payload['store_order_id']::varchar                     as store_order_id
    , payload['order_type']::varchar                         as order_type
    , payload['sales_channel']::varchar                      as sales_channel
    , payload['po_id']::varchar                              as po_id
    , nullif(to_json(payload['additional_details']), 'null') as additional_details_json
    , nullif(to_json(payload['taxes']), 'null')              as taxes_json
    , _inserted_at
from raw
