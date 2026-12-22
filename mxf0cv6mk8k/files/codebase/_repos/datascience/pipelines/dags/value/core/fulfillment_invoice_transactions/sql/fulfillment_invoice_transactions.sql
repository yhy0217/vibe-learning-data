-- One row per ShipBob billing transaction.
--
-- `invoice_type` comes from the invoice for its enum spelling (`AdditionalFee`, not the
-- transaction's `Additional Fee`); `invoice_date` comes from the transaction so the
-- amend slice survives an invoice that failed to land.
--
-- Every join is `left`, to pin the grain to the transaction. The contract's `not_null`
-- rules are what fail loudly where `join` would silently drop rows.
with centers as (
    -- `name` is not unique in the dimension, so collapse it before joining.
    select
          name
        , fulfillment_center_key
    from core_value.fulfillment_centers
    qualify row_number() over (partition by name order by fulfillment_center_key) = 1
)

-- A transaction names no ShipBob account. The brand comes from whatever the row does
-- reference -- its shipment, WRO or URO -- else from the InventoryId in
-- additional_details_json, which is all a storage line carries.
, brand_by_shipment as (
    select distinct
          shipment_id
        , user_id::varchar as shipbob_brand_id
    from raw_shipbob.shipbob_shipments
    where shipment_id is not null
)

, brand_by_wro as (
    select distinct
          wro_id
        , user_id as shipbob_brand_id
    from raw_shipbob.shipbob_warehouse_receiving_order_items
)

, brand_by_uro as (
    -- A URO that ShipBob moves to another account keeps a row under each, since the
    -- loader never deletes. The account that owns the linked WRO wins, else the lowest
    -- user_id: the same rule core_value.fulfillment_unidentified_inbound_shipments uses.
    select
          u.uro_id
        , u.user_id::varchar as shipbob_brand_id
    from proj_fulfilled_by_faire.shipbob_unidentified_receiving_orders u
        left join brand_by_wro bw
            on bw.wro_id = u.linked_wro_id
    where u.uro_id is not null
    qualify row_number() over (
        partition by u.uro_id
        order by iff(bw.shipbob_brand_id = u.user_id::varchar, 0, 1), u.user_id
    ) = 1
)

, brand_by_inventory as (
    select distinct
          inventory_id
        , user_id::varchar as shipbob_brand_id
    from raw_shipbob.shipbob_inventory
)

, wro_by_box as (
    -- ShipBob types a box the same as a receiving order -- reference_type 'WRO' -- and
    -- names neither, so which one a row references is inferred from the fee:
    -- `WRO Label Fee` is billed per box label, everything else against the order.
    -- Asserted by invoice_transactions__wro_reference_split_holds. A distinct
    -- 'WROBox' type was requested of ShipBob on 2026-09-30; until it ships the
    -- inference stands. See docs/explanation/shipbob-wro-box-references.md.
    -- A box belongs to one order, so this cannot fan the fact out.
    select distinct
          box_id
        , wro_id
    from raw_shipbob.shipbob_warehouse_receiving_order_boxes
)

, billed as (
    -- CreditReason is parsed once: the mapping reads it, and the column carries it.
    -- Same window as the outer where / fill_condition.
    select
          t.*
        , nullif(
              try_parse_json(t.additional_details_json):CreditReason::varchar, ''
          ) as credit_reason
    from raw_shipbob.shipbob_invoice_transactions t
    where t.invoice_date >= dateadd(
        'day', {{ -(params.lookback_days | int(14)) }}, '{{ ds }}'::date
    )
)

select
      t.transaction_id                                   as invoice_transaction_id
    , t.invoice_id                                       as invoice_id
    , i.invoice_type                                     as invoice_type
    , coalesce(fb.fulfillment_brand_key, '-1')           as fulfillment_brand_key
    -- The account the row resolved to, kept whether or not the dimension has it.
    , coalesce(
          bs.shipbob_brand_id
        , bw.shipbob_brand_id
        , bu.shipbob_brand_id
        , bi.shipbob_brand_id
      )                                                  as shipbob_brand_id
    -- Joined on the display name: the transaction carries no fc_id.
    , coalesce(c.fulfillment_center_key, '-1')           as fulfillment_center_key
    -- TEMPORARY. Drop once fulfillment_center_key resolves on every row; until then
    -- this keeps a charge at an unmodelled center attributable.
    , t.fulfillment_center                               as shipbob_fulfillment_center
    , t.invoice_date                                     as invoice_date
    , t.charge_date                                      as charge_date
    -- The period billed, on range-billed fees like storage. Null on point charges.
    , t.charge_start_date                                as charge_start_date
    , t.charge_end_date                                  as charge_end_date
    -- Four decimals, not the usual two: ShipBob bills line items at four (fuel
    -- surcharge at $9.3202), and rounding each to cents drifts an invoice off its total.
    , t.amount::number(18,4)                             as amount
    , t.currency_code                                    as currency
    , t.transaction_type                                 as transaction_type
    -- Carried verbatim, so an 'UNMAPPED' cost_category can be traced to its fee.
    , t.transaction_fee                                  as transaction_fee
    , case
          -- TODO(DFIS-292): Elwood 2 is cost plus, so an activity-based line there that
          -- matches a non-Elwood-2 rate-card charge is reimbursed and is not cost.
          -- Held back until `is_cost_plus_line`, `is_pass_through` and `detail` have
          -- agreed definitions. Until then reimbursed lines count as real cost.
          -- when is_cost_plus_fc
          --      and not is_cost_plus_line
          --      and not is_pass_through
          --      and detail is not null
          --      and t.transaction_fee not in ('Credit', 'Payment')
          --     then 'Excluded - Credits'

          when t.transaction_fee in (
              'WRO Receiving Fee', 'WRO Label Fee', 'Breakdown Case Fee',
              'Inbound Exceptions Fee'
          ) then 'Receiving Cost'

          when t.transaction_fee in (
              'Per Pick Fee', 'B2C order processing fee', 'B2B - Each Pick Fee',
              'B2B - Case Pick Fee', 'B2B - Pallet Pack Fee', 'B2B - Order Fee',
              'B2B - Label Fee', 'Kitting Fee', 'Fragile Item', 'Hazmat',
              'VAS - Paid Requests', 'Custom Packaging Pick Fee',
              'Marketing Insert Pick Fee'
          ) then 'Pick and Pack Cost'

          -- ShipBob itemises each carrier surcharge as its own fee, and bills a peak
          -- adder as a separate '<surcharge> - Peak Surcharge' line.
          when t.transaction_fee in (
              'Shipping', 'B2B - ShipBob Freight Fee', 'Outsourced Fuel Surcharge',
              'WMS - Fuel Surcharge', 'Residential Surcharge',
              'Delivery Area Surcharge', 'Shipbob Freight Fee - Accessorial',
              'Address Correction', 'International Duties', 'Package Intercept',
              'Return Label', 'Large Package Surcharge',
              'Large Package Surcharge - Peak Surcharge',
              'Additional Handling Surcharge',
              'Additional Handling Surcharge - Peak Surcharge',
              'Peak Season Surcharge', 'Dimensions Non-Standard Non-Compliance Fee',
              'Signature Required Surcharge', 'Insurance Surcharge'
          ) then 'Outbound Shipping Cost'

          when t.transaction_fee in (
              'Packaging Fee', 'B2B - Pallet Material Charge', 'B2B - Supplies'
          ) then 'Packaging Cost'

          when t.transaction_fee in ('Warehousing Fee', 'URO Storage Fee')
              then 'Storage Cost'
          when t.transaction_fee in ('Indirect Labor Fee') then 'Indirect Labor'
          when t.transaction_fee in ('Support Ticket Fee') then 'Customer Operations'
          when t.transaction_fee in ('Capex Fee')
              then 'Warehouse Racking & Equipment'

          when t.transaction_fee in (
              'ITO - Pallet Pack Fee', 'ITO - ShipBob Freight Fee'
          ) then 'Inventory Transfer Cost'

          when t.transaction_fee in (
              'Additional Billing Fees', 'EDI Connection Fee',
              'Return to sender - Processing Fees',
              'Return Processed by Operations Fee', 'B2B - Disposal Fee'
          ) then 'Other'

          -- A Credit with this reason reverses a carrier label. Other Credits stay
          -- excluded: goodwill, claims, picking errors, and Credit-fee refunds.
          when t.transaction_fee = 'Credit'
               and t.credit_reason = 'No Carrier Tracking'
              then 'Outbound Shipping Cost'
          when t.transaction_fee in ('Credit')  then 'Excluded - Credits'
          when t.transaction_fee in ('Payment') then 'Excluded - Payments'

          else 'UNMAPPED'
      end                                                as cost_category
    -- Only Credit lines carry one; a Credit-fee refund carries it empty.
    , t.credit_reason                                    as credit_reason
    -- Each Core key keeps its vendor id beside it: the keys resolve on a subset, and
    -- the id is what reconciles against a ShipBob invoice and what lets a key be
    -- backfilled later.
    --
    -- `reference_type` is not carried: every type it can take now has its own id
    -- column, so the populated one says which. A type the source adds would land in
    -- none of them, which invoice_transactions__no_new_reference_types catches.
    , coalesce(fs.fulfillment_shipment_key, '-1')        as fulfillment_shipment_key
    , case when t.reference_type = 'Shipment'
           then nullif(t.reference_id, '') end           as shipbob_shipment_id
    , coalesce(
          fis.fulfillment_inbound_shipment_key
        , fis_via_box.fulfillment_inbound_shipment_key
        , '-1'
      )                                                  as fulfillment_inbound_shipment_key
    -- A `WRO Label Fee` row references the box, not the order, so it resolves only
    -- through wro_by_box -- never falling back to reference_id, which would put a box
    -- id in this column. The box id itself stays in the raw layer, reachable from
    -- invoice_transaction_id.
    , case when t.reference_type = 'WRO'
           then iff(
                    t.transaction_fee = 'WRO Label Fee'
                  , bx.wro_id
                  , nullif(t.reference_id, '')
                )
           end                                           as shipbob_wro_id
    -- The box ShipBob billed, on those same label charges. Read straight off
    -- reference_id, not the box feed, so it survives a box the feed has not caught up
    -- to -- which is why it is populated on rows where shipbob_wro_id is not. The two
    -- are different entities and neither ever falls back to the other.
    , case when t.reference_type = 'WRO'
                and t.transaction_fee = 'WRO Label Fee'
           then nullif(t.reference_id, '') end           as shipbob_wro_box_id
    , coalesce(fuis.fulfillment_unidentified_inbound_shipment_key, '-1')
                                                         as fulfillment_unidentified_inbound_shipment_key
    , case when t.reference_type = 'URO'
           then nullif(t.reference_id, '') end           as shipbob_uro_id
    -- The remaining types have no Core table to key against, so the id is all there is.
    , case when t.reference_type = 'Return'
           then nullif(t.reference_id, '') end           as shipbob_return_id
    , case when t.reference_type = 'TicketNumber'
           then nullif(t.reference_id, '') end           as shipbob_support_ticket_id
    , case when t.reference_type = 'TransferPlan'
           then nullif(t.reference_id, '') end           as shipbob_transfer_plan_id
    , current_timestamp()::timestamp_ntz                 as _inserted_at
from billed t
    left join raw_shipbob.shipbob_invoices i
        on i.invoice_id = t.invoice_id
    left join centers c
        on c.name = t.fulfillment_center
    left join brand_by_shipment bs
        on t.reference_type = 'Shipment'
        and bs.shipment_id = t.reference_id
    left join wro_by_box bx
        on t.reference_type = 'WRO'
        and bx.box_id = t.reference_id
    -- On a label fee the order is reached through the box, the same hop shipbob_wro_id
    -- uses. Joining on reference_id alone never matches one, since that is a box id.
    left join brand_by_wro bw
        on t.reference_type = 'WRO'
        and bw.wro_id = iff(
                t.transaction_fee = 'WRO Label Fee'
              , bx.wro_id
              , nullif(t.reference_id, '')
            )
    left join brand_by_uro bu
        on t.reference_type = 'URO'
        and bu.uro_id = t.reference_id
    left join brand_by_inventory bi
        on bi.inventory_id = try_parse_json(t.additional_details_json):InventoryId::varchar
    -- A couple of accounts appear in the feeds but not the dimension; they get the '-1'
    -- sentinel rather than a dangling foreign key.
    left join core_value.fulfillment_brands fb
        on fb.shipbob_brand_id = coalesce(
               bs.shipbob_brand_id
             , bw.shipbob_brand_id
             , bu.shipbob_brand_id
             , bi.shipbob_brand_id
           )
    left join core_value.fulfillment_shipments fs
        on t.reference_type = 'Shipment'
        and fs.shipbob_shipment_id = t.reference_id
    left join core_value.fulfillment_inbound_shipments fis
        on t.reference_type = 'WRO'
        and fis.shipbob_wro_id = t.reference_id
    left join core_value.fulfillment_inbound_shipments fis_via_box
        on fis_via_box.shipbob_wro_id = bx.wro_id
    left join core_value.fulfillment_unidentified_inbound_shipments fuis
        on t.reference_type = 'URO'
        and fuis.shipbob_uro_id = t.reference_id
-- Must stay identical to the operator's fill_condition.
where t.invoice_date >= dateadd(
    'day', {{ -(params.lookback_days | int(14)) }}, '{{ ds }}'::date
)
