-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

-- Replication progress gate for shipping.fulfillment_product_vendor_matches.
-- Uses Fivetran's connector sync_end watermark (not business updated_at), so a
-- healthy connector keeps passing when zero vendor-match rows change, while a
-- stalled or paused connector holds the rebuild.
select
    coalesce(
          max(l.time_stamp) >= dateadd(
              'hour'
            , -24
            , convert_timezone('UTC', current_timestamp())::timestamp_ntz
          )
        , false
    ) as is_vendor_matches_fresh
-- Reads the ANALYTICS.FIVETRAN_LOG (and SANDBOX_ANALYTICS.FIVETRAN_LOG) views over
-- RAW.FIVETRAN_LOG: they cast time_stamp to UTC timestamp_ntz and remain readable in
-- sandbox/developer roles where the RAW database is restricted.
from fivetran_log.connection c
    join fivetran_log.log l
        on l.connection_id = c.connection_id
where c.connection_name = 'fivetran__cockroachdb__production__shipping_'
    and coalesce(c.paused, false) = false
    and not c._fivetran_deleted
    and l.message_event = 'sync_end'
    and l.event = 'INFO'
    and l.time_stamp >= dateadd(
        'day'
      , -2
      , convert_timezone('UTC', current_timestamp())::timestamp_ntz
    )
