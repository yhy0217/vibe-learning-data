-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- One row per unidentified inbound shipment: inventory that reached a ShipBob
-- fulfillment center without a receiving order to attach it to.
--
-- ShipBob calls these unidentified receiving orders. Column names follow the backend's
-- inbound-shipment vocabulary, matching core_value.fulfillment_inbound_shipments, so the
-- eventual swap to a production URO table is a source change only. That table does not
-- exist yet, so fulfillment_unidentified_inbound_shipment_token is left out rather than
-- reserved as null -- unlike inbound shipments, nothing is known about its shape.
--
-- Ops resolves one by linking it to a receiving order, which can take months, so
-- linked_fulfillment_inbound_shipment_key is '-1' on the ones still open. LINKED_AT is
-- what separates those from a link the dimension is missing: it tracks the
-- source's own link timestamp, so a resolved key without it -- or the reverse -- means
-- the two have drifted apart, which the contract asserts against.
--
-- Timestamps arrive as ISO text with an offset, every one +00:00 so far.
-- convert_timezone guards the case where ShipBob emits a local offset instead:
-- try_to_timestamp_ntz would keep that wall-clock reading and silently shift the row.

select
      md5(u.uro_id)                      as fulfillment_unidentified_inbound_shipment_key
    , u.uro_id                           as shipbob_uro_id
    -- '-1' sentinel, never null, per docs/explanation/key-id-token-conventions.md.
    , coalesce(fb.fulfillment_brand_key, '-1')
        as fulfillment_brand_key
    , coalesce(fis.fulfillment_inbound_shipment_key, '-1')
        as linked_fulfillment_inbound_shipment_key
    , u.reason                           as vendor_reason
    , convert_timezone('UTC', try_to_timestamp_tz(u.created_date))::timestamp_ntz
        as created_at
    , convert_timezone('UTC', try_to_timestamp_tz(u.linked_wro_date))::timestamp_ntz
        as linked_at
    , current_timestamp()::timestamp_ntz as _inserted_at
from proj_fulfilled_by_faire.shipbob_unidentified_receiving_orders u
    left join core_value.fulfillment_brands fb
        on fb.shipbob_brand_id = u.user_id::varchar
    left join core_value.fulfillment_inbound_shipments fis
        on fis.shipbob_wro_id = u.linked_wro_id
-- The loader upserts on (user_id, uro_id) and never deletes, so a URO that ShipBob moves
-- to another account keeps a row under each. Nothing records which row loaded last, so
-- the account that owns the linked WRO wins. With no link, or no owner among the rows,
-- the lowest user_id does: arbitrary, but deterministic.
qualify row_number() over (
    partition by u.uro_id
    order by iff(fis.fulfillment_brand_key = fb.fulfillment_brand_key, 0, 1), u.user_id
) = 1

union all

-- Null record; see docs/explanation/key-id-token-conventions.md.
select
      '-1'                               as fulfillment_unidentified_inbound_shipment_key
    , null                               as shipbob_uro_id
    , '-1'                               as fulfillment_brand_key
    , '-1'                               as linked_fulfillment_inbound_shipment_key
    , null                               as vendor_reason
    , null                               as created_at
    , null                               as linked_at
    , current_timestamp()::timestamp_ntz as _inserted_at
