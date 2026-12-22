-- Every fee the amend just wrote maps to a cost category.
--
-- ShipBob starts billing a new fee name without notice, and the mapping's `else`
-- lands it in 'UNMAPPED', where it drops out of every category total. This names
-- it the day it lands so it can be mapped; the task is optional, so it warns
-- without failing the DAG. Break the rows down by transaction_fee to see which.
--
-- Bounded to the window the amend rewrote, so a fee mapped since is not reported
-- again from rows the amend has not revisited.
select count(*) = 0
from core_value.fulfillment_invoice_transactions
where invoice_date >= dateadd(
    'day', {{ -(params.lookback_days | int(14)) }}, '{{ ds }}'::date
)
    and cost_category = 'UNMAPPED'
