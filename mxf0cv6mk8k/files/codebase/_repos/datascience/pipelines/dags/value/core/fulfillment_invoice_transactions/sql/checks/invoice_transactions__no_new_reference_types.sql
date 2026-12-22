-- Every reference_type the source emits must have an id column in the fact to land in.
--
-- A type this does not name would be silently dropped: the fact carries no
-- reference_type, so the charge would arrive with every id column null and look like a
-- settlement row. This is the only thing standing between that and a wrong answer.
--
-- Older extracts also show 'FC' and 'Default'; the API has not returned either for any
-- invoice it serves today, so they are deliberately absent. If one comes back this
-- fails, which is the intent -- decide whether it needs a column before it lands.
--
-- Bounded to the same window the amend rewrote, so it never scans full history.
select count(*) = 0
from raw_shipbob.shipbob_invoice_transactions
where invoice_date >= dateadd(
    'day', {{ -(params.lookback_days | int(14)) }}, '{{ ds }}'::date
)
    and reference_type is not null
    and reference_type not in (
        'Shipment'
      , 'WRO'
      , 'URO'
      , 'Return'
      , 'TicketNumber'
      , 'TransferPlan'
    )
