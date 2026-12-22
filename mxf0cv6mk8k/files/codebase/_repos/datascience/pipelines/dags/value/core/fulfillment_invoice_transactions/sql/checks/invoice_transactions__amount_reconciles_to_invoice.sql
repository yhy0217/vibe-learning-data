-- Every invoice's total should equal the sum of the fact rows carrying its id.
--
-- This is the fan-out detector. The fact left-joins two tables; if either ever returns
-- more than one row per transaction the sum inflates and nothing else in the contract
-- would notice, because the primary key would still be unique per source row.
--
-- Mirrors the ingest layer's invoices__amount_matches_transactions in three ways, so a
-- failure here means the Core build broke rather than the source being mid-settlement:
-- the 1-cent tolerance (source amounts are FLOAT and the fact casts to NUMBER(18,2)),
-- the exclusion of Payment invoices, and the 2-day lag on invoice_date. Bounded to the
-- same window the amend rewrote so it never scans full history.
select count(*) = 0
from (
    select
          i.invoice_id
        , i.amount                                    as invoice_amount
        , round(coalesce(sum(f.amount), 0), 2)        as fact_total
    from raw_shipbob.shipbob_invoices i
        left join core_value.fulfillment_invoice_transactions f
            on f.invoice_id = i.invoice_id
    where i.invoice_type != 'Payment'
        and i.invoice_date >= dateadd(
            'day', {{ -(params.lookback_days | int(14)) }}, '{{ ds }}'::date
        )
        and i.invoice_date <= dateadd('day', -2, '{{ ds }}'::date)
    group by 1, 2
    having round(abs(i.amount - round(coalesce(sum(f.amount), 0), 2)), 2) > 0.01
) mismatches
