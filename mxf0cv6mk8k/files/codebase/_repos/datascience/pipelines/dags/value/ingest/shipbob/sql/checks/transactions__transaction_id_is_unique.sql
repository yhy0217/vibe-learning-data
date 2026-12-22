-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

-- transaction_id should be unique across all invoice transactions.
select count(*) = 0
from (
    select transaction_id
    from __SCHEMA__.shipbob_invoice_transactions
    group by 1
    having count(*) > 1
) duplicates
