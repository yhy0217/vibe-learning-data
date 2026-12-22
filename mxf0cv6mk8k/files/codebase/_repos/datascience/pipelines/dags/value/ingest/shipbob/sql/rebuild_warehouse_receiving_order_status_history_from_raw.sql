-- One row per status event of each receiving order's `status_history`, typed as-is.
-- The element's `id` is ShipBob's id for the status itself (one per label), not for
-- the event, so it is an attribute here.
-- Labels are the history's own spaced form ("Processing At Hub"), not the order's
-- status enum ("ProcessingAtHub"); they are stored as received.
--
-- Deduped, because the ShipBob API has historically returned exact duplicate events:
-- the same element listed more than once in one order's history. Only elements that
-- match on status, raw timestamp and id collapse. The contract still asserts
-- (user_id, wro_id, status, status_at) is unique, so events that share that key but
-- differ anywhere else fail loudly instead of being silently collapsed.
--
-- Plain flatten (no outer): an order with no history yields no event rows.
with raw as (
    select
          user_id
        , wro_id
        , parse_json(raw_payload) as payload
    from __SCHEMA__.shipbob_raw_warehouse_receiving_orders
),
events as (
    select distinct
          raw.wro_id                    as wro_id
        , raw.user_id                   as user_id
        , e.value['status']::varchar    as status
        , e.value['timestamp']::varchar as status_timestamp
        , e.value['id']::varchar        as status_id
    from raw
        join lateral flatten(input => raw.payload['status_history']) e
)
select
      events.wro_id                                 as wro_id
    , events.user_id                                as user_id
    , events.status                                 as status
    , try_to_timestamp_ntz(events.status_timestamp) as status_at
    , events.status_id                              as status_id
    , current_timestamp()::timestamp_ntz            as _inserted_at
from events
