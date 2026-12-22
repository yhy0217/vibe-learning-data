-- Every CreditReason on a Credit line is one we have already classified.
--
-- `No Carrier Tracking` maps to Outbound Shipping Cost; every other known reason
-- stays Excluded - Credits. A reason this does not name would also fall through
-- to Excluded, so it never trips UNMAPPED -- this is what names it the day it
-- lands. The task is optional, so it warns without failing the DAG.
--
-- Null credit_reason is a Credit-fee refund and is allowed.
--
-- Bounded to the window the amend rewrote, so a reason classified since is not
-- reported again from rows the amend has not revisited.
select count(*) = 0
from core_value.fulfillment_invoice_transactions
where invoice_date >= dateadd(
    'day', {{ -(params.lookback_days | int(14)) }}, '{{ ds }}'::date
)
    and transaction_fee = 'Credit'
    and credit_reason is not null
    and credit_reason not in (
        'No Carrier Tracking'
      , 'B2B - FC Ops Error'
      , 'Claim for Damaged Order'
      , 'Claim for Lost Order'
      , 'Courtesy'
      , 'Courtesy - Orders'
      , 'Delayed Order/ShipBob'
      , 'Delivered Not Arrived'
      , 'Lost Inventory'
      , 'Operations Error'
      , 'Picking Error'
      , 'Picking Error - FC cost'
      , 'Picking Error - Manufacturing cost'
      , 'Receiving Error'
      , 'Tech Bugs'
    )
