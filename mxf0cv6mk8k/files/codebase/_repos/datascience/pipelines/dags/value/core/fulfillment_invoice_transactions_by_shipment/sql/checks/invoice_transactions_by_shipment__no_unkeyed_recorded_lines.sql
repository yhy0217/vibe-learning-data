-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- No outbound line is keyed '-1' while its ShipBob shipment id is on a recorded
-- shipment.
--
-- The rollup groups on the invoice fact's key, so such a line is left out of it and of
-- the summary. The fact resolves the key only when an amend writes the line, so this
-- happens when a line ages out of the amend window before its shipment reaches the
-- shipments fact. A wider lookback_days run of the invoice fact re-keys it.
select count(1) = 0
from core_value.fulfillment_invoice_transactions it
    join core_value.fulfillment_shipments fs
        on fs.shipbob_shipment_id = it.shipbob_shipment_id
where it.cost_category = 'Outbound Shipping Cost'
    and it.fulfillment_shipment_key = '-1'
    and fs.fulfillment_shipment_key != '-1'
