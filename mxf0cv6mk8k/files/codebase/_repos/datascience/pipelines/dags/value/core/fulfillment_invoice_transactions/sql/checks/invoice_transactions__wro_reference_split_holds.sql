-- ShipBob types both receiving orders and their boxes as reference_type 'WRO', and
-- names neither. The fact tells them apart by fee -- `WRO Label Fee` references a box,
-- every other WRO fee references the order -- which is inference, not something the
-- source declares. This asserts that inference still holds.
--
-- It fires only on positive proof of a swap: a label fee whose reference is a known
-- receiving order, or a non-label WRO fee whose reference is a known box. Because both
-- feeds are incomplete, an unrecognised id proves nothing and is ignored -- so this
-- cannot false-positive on feed staleness, only on the rule actually being wrong.
--
-- No such row has been observed, and the two id spaces have never overlapped.
--
-- Delete this check once ShipBob returns a distinct 'WROBox' reference_type, requested
-- 2026-09-30 -- there is nothing to assert once the source says which entity it means.
-- See docs/explanation/shipbob-wro-box-references.md.
select count(*) = 0
from raw_shipbob.shipbob_invoice_transactions t
    left join (
        select wro_id as id from raw_shipbob.shipbob_warehouse_receiving_orders
    ) w
        on w.id = t.reference_id
    left join (
        select box_id as id
        from raw_shipbob.shipbob_warehouse_receiving_order_boxes
    ) b
        on b.id = t.reference_id
where t.reference_type = 'WRO'
    and t.invoice_date >= dateadd(
        'day', {{ -(params.lookback_days | int(14)) }}, '{{ ds }}'::date
    )
    and (
        (t.transaction_fee = 'WRO Label Fee' and w.id is not null)
        or (t.transaction_fee != 'WRO Label Fee' and b.id is not null)
    )
