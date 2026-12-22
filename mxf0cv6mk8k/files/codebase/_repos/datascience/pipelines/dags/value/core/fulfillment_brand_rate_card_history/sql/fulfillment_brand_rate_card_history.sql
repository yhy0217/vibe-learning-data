-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

select
      md5(
          concat_ws(
              '|'
              -- coalesce is defensive: concat_ws skips nulls, so without it
              -- ('a', null, 'b') and ('a', 'b', null) would hash alike.
            , coalesce(rate_card_phase, '')
            , coalesce(cost_item, '')
            , coalesce(charge_type, '')
              -- explicit format so the key never depends on Snowflake's
              -- implicit timestamp-to-string cast
            , to_char(valid_from, 'YYYY-MM-DD HH24:MI:SS.FF9')
          )
      )                                    as fulfillment_brand_rate_card_key
    , rate_card_phase                      as rate_card_type
    , cost_item                            as cost_item_category
    , charge_type                          as cost_item
    , min_cu_in
    , max_cu_in
    , rate_amount                          as amount
    , rate_currency                        as currency
    , valid_from
    , valid_to
    , convert_timezone('UTC', current_timestamp())::timestamp_ntz as _inserted_at
from seed_value.fulfillment_brand_rate_card_history

union all

-- Null record; see docs/explanation/key-id-token-conventions.md.
select
      '-1'                                 as fulfillment_brand_rate_card_key
    , null                                 as rate_card_type
    , null                                 as cost_item_category
    , null                                 as cost_item
    , null                                 as min_cu_in
    , null                                 as max_cu_in
    , null                                 as amount
    , null                                 as currency
    , null                                 as valid_from
    , null                                 as valid_to
    , convert_timezone('UTC', current_timestamp())::timestamp_ntz as _inserted_at
