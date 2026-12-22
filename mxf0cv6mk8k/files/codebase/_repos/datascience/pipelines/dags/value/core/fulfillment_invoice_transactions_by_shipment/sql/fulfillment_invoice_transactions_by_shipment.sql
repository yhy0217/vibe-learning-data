-- owning_department: Finance
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- One row per billed outbound fulfillment shipment, with what ShipBob billed Faire to
-- ship it, broken down by fee.
--
-- Only shipments with an outbound line are here; fulfillment_shipments_summary left
-- joins this onto every shipment, so an uninvoiced one reads null there.
--
-- Grouped on the invoice fact's fulfillment_shipment_key. A line whose shipment the
-- backend never recorded keeps '-1' and stays out. The fact resolves the key only when
-- an amend writes the line, so a recorded shipment's line can be stuck on '-1' too;
-- invoice_transactions_by_shipment__no_unkeyed_recorded_lines warns on that.
--
-- Every line is summed, so ShipBob's charge, refund and re-bill on the same shipment
-- net to what was finally billed, less any credit given back against that shipping.
-- Each named fee sums to 0, not null, and other_surcharges takes whatever the named
-- buckets do not, so the buckets always add up to the total.
select
      fulfillment_shipment_key                              as fulfillment_shipment_key
    -- 1:1 with the key; grouped on both so a split fails the contract's uniqueness.
    , shipbob_shipment_id                                   as shipbob_shipment_id
    , sum(amount)                                           as shipbob_billed_shipping_cost
    , sum(iff(transaction_fee = 'Shipping', amount, null))  as shipbob_billed_base_shipping_cost
    , sum(iff(
          transaction_fee = 'Outsourced Fuel Surcharge', amount, 0
      ))                                                    as shipbob_billed_fuel_surcharge
    , sum(iff(
          transaction_fee = 'Residential Surcharge', amount, 0
      ))                                                    as shipbob_billed_residential_surcharge
    , sum(iff(
          transaction_fee = 'Additional Handling Surcharge', amount, 0
      ))                                                    as shipbob_billed_additional_handling_surcharge
    , sum(iff(
          transaction_fee = 'Large Package Surcharge', amount, 0
      ))                                                    as shipbob_billed_large_package_surcharge
    , sum(iff(
          transaction_fee in (
              'Large Package Surcharge - Peak Surcharge'
            , 'Additional Handling Surcharge - Peak Surcharge'
            , 'Peak Season Surcharge'
          )
        , amount
        , 0
      ))                                                    as shipbob_billed_peak_surcharge
    , sum(iff(
          transaction_fee not in (
              'Shipping'
            , 'Outsourced Fuel Surcharge'
            , 'Residential Surcharge'
            , 'Additional Handling Surcharge'
            , 'Large Package Surcharge'
            , 'Large Package Surcharge - Peak Surcharge'
            , 'Additional Handling Surcharge - Peak Surcharge'
            , 'Peak Season Surcharge'
            , 'Credit'
          )
        , amount
        , 0
      ))                                                    as shipbob_billed_other_surcharges
    -- Only a credit the fact maps to outbound shipping, which is a reversed label.
    , sum(iff(transaction_fee = 'Credit', amount, 0))       as shipbob_billed_shipping_credits
    , max(invoice_date)                                     as shipbob_last_invoiced_date
    , current_timestamp()::timestamp_ntz                    as _inserted_at
from core_value.fulfillment_invoice_transactions
where cost_category = 'Outbound Shipping Cost'
    and fulfillment_shipment_key != '-1'
group by 1, 2
