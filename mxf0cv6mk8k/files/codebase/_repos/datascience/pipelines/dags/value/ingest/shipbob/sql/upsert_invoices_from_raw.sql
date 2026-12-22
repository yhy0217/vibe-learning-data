-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

select
      invoice_id
    , try_to_date(parse_json(raw_payload)['invoice_date']::varchar)   as invoice_date
    , parse_json(raw_payload)['invoice_type']::varchar                as invoice_type
    , parse_json(raw_payload)['amount']::float                        as amount
    , coalesce(parse_json(raw_payload)['currency_code']::varchar, '') as currency_code
    , parse_json(raw_payload)['running_balance']::float               as running_balance
    , _inserted_at
from __SCHEMA__.shipbob_raw_invoices
where _inserted_at = '{{ ts }}'::timestamp_ntz
