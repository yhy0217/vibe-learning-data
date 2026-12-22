-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment

-- transaction_id should never be null or empty; Shipbob has always supplied a natural
-- ULID historically, so this makes it loud immediately if that ever changes.
select count_if(transaction_id is null or transaction_id = '') = 0
from __SCHEMA__.shipbob_invoice_transactions
