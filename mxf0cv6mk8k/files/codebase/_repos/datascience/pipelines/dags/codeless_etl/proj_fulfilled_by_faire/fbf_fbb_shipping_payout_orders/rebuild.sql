-- owner: somsakul.somboon@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 0 15 * * 0
-- dag_args: {"start_date": datetime(2026, 12, 13, 15), "catchup": False, "max_active_runs": 1}

-- Shipping-cost split on FbB orders of live FbF brands, today vs the Patch, at brand-order grain. Rebuild mode,
-- one row per FbB brand order created from 2026-07-08. Runs weekly on Sundays with the replen mart.
-- NOTE the header ends at the first comment line without a colon, so keep this line colon-free.
--
-- WHAT IT ANSWERS. When a live Fulfilled by Faire (FbF) brand ships an order itself (Fulfilled by Brand, FbB),
-- who paid the carrier bill, the brand or Faire. Roll up by brand, week or program with the usd columns and
-- divide by fbb_gmv_usd to get the share-of-GMV view used in the shipping-estimate docs.
--   population = every FbB order of a live FbF brand (US retailers, shipped, not cancelled)
--   is_split   = the order reached the warehouse-estimate payout check AND has an FbF sibling from the same brand
--                on the same retailer order. These are the orders the shipping-estimate fix touches.
-- and two scenarios per order
--   today      = what the payout actually did (warehouse estimate $E computed on the FbB order alone)
--   patch      = what it would have done had $E been the residual cost of adding the FbB items to the box Faire
--                was already shipping (the "Patch", Notion doc 3d82efb5c25a8189a763d51be90e7ca4). Split orders only.
--
-- HOW TODAY IS BUILT. The first block replays the backend payout waterfall per FbB order, mirroring
-- DbShipmentItem.toPayoutView, PayoutShipmentCalculationWithReceipt, PayoutOrderCalculationWithReceipt
-- .calculateShippingCostsForPayoutFee and FbfEstimatedShippingCostEligibility. It yields per order
--   x_usd        = the brand's carrier bill on its parcel(s)
--   e_usd        = the standalone warehouse estimate (latest version, 20% cap already applied in prod)
--   brand_usd    = the brand's economic burden under the branch the payout took
--   retailer_usd = shipping the retailer paid Faire at checkout (netted out of Faire's share)
-- Faire net = x_usd - brand_usd - retailer_usd.
--
-- HOW THE PATCH IS BUILT. Per split order with a ShipBob-invoiced FbF sibling
--   brand box    = (sum over the FbB order's shipped items of fitted SKU scale weight x qty + brand packaging oz) x the
--                  brand's billable/scale ratio (dim-weight allowance). Items with no fitted weight are priced by their
--                  value x the brand's median billable oz per GMV dollar; an order with no fitted item at all is
--                  FbB GMV x that rate. brand_box_method = sku weights / mixed / gmv rate.
--   combined_oz  = sibling billable weight + brand box
--   curve        = single-parcel curve if more than half of the brand's own warehouse orders within 5 oz of
--                  combined_oz shipped as one package (widen to 50 oz if none within 5), else median curve, times a
--                  zone multiplier for the sibling's lane. The curve is fit on SETTLED parcels only (see the sibling
--                  block): ShipBob's first charge is provisional and about 2x contract, reversed days later.
--   residual $E  = max(0, curve[100-oz bucket of combined_oz] - what ShipBob invoiced Faire for the sibling, settled)
--                  x this order's share of FbB GMV among orders sharing that sibling
--   shift        = brand pays max(0, x - residual $E) instead of brand_usd; the difference moves Faire -> brand
-- Split orders whose sibling has no usable shipping data (no row in either source, or zero billable weight or
-- cost) are NOT priced. patch_method = 'no sibling data', patch_shift_usd and the two patch dollar columns are
-- null, so any rollup of the patch columns covers modelled orders only. Compare today against patch on the same
-- rows (where patch_shift_usd is not null) or the two lines have different denominators. The earlier ratio fill
-- (39% of Faire's reimbursement) was dropped 2026-09-22 for accuracy. Non-split orders have null patch columns.
--
-- SIBLING WEIGHT AND COST come from ShipBob's billing lines, with the shipment export as a weight-only fallback
--   Billing    etl.fulfillment_ops_shipment       ShipBob's billing feed, loaded weekly to S3 by fulfillment_ops_cost_ingestion,
--              + _temp.fbf_shipbob_billing_export_latest  one to two weeks behind ship date and missing some lines; the export
--                                                 (data (15).xlsx) is the same feed pulled straight from ShipBob, newer and
--                                                 fuller. Deduped per billing line, see billing_lines. Transaction grain
--                                                 (charge, refund, rebill lines per parcel), so weight is taken once per
--                                                 tracking id where one exists and cost is the net of all the order's lines
--   Weight  1. billing lines                      billable_weight_oz as ShipBob billed it, store_order_id = Faire bo_ token
--           2. _temp.fbf_shipbob_ops_export_latest the ShipBob shipment export (data (12).xlsx, all brands, one row per
--                                                 parcel, orders through 2026-09-01). Weights only, it has no cost column
--   Cost       billing lines                      original_invoice, net of the order's charge and refund lines, settled
--                                                 parcels only, when above zero
-- A sibling counts as usable (patch_method = modelled) when weight and cost are both above zero. Weight is the binding
-- input for recent orders (neither source reaches the last one to two weeks); cost is the binding input for the Aug 2026
-- orders where ShipBob posted $0. Replace the export with DS's daily parcel feed when it lands.
--
-- STATIC MODEL INPUTS in _temp, all loaded by exports/fbf_sot_20260825/fit_model_inputs.py (faire repo) from
-- etl.fulfillment_ops_shipment read once per tracking id. Frozen on purpose so week-over-week movement in this table
-- is the payout, not the model; rerun the script deliberately, with a doc update, not on a schedule.
--   _temp.fbf_shipbob_billing_export_latest      ShipBob billing export (data (15).xlsx, lines 2026-06-10 to 2026-09-27),
--                                                same columns as etl.fulfillment_ops_shipment; unioned into billing_lines.
--                                                Reload from the next export, the DAG dedupes against the feed
--   _temp.fbf_shipbob_ops_export_latest          per FbF brand order from the latest ShipBob shipment export
--                                                (data (12).xlsx). Sibling weight fallback only
--   _temp.fbf_sku_weights_v2                     scale weight per product option (non-negative least squares on FbF
--                                                order scale weights), n_orders it was seen in
--   _temp.fbf_brand_packaging_v2                 per brand: packaging oz (fit intercept) and billable/scale ratio
--   _temp.fbf_brand_oz_per_gmv_v2                per brand: median billable oz per GMV dollar, the fallback rate
--   _temp.fbf_shipbob_ops_weight_v2              per FbF brand order: packages, billable oz, cost, zone, settled flag;
--                                                the brand box-count history behind the single-parcel vs median choice
--   _temp.fbf_shipbob_cost_curve_v2              17 x 100-oz buckets, version settled_v2: median and single-parcel net
--                                                charge on settled parcels, thin buckets borrow the original curve
--   _temp.fbf_shipbob_zone_mult_v2               zone multiplier on that curve, fit on settled parcels
-- The v1 tables (_temp.fbf_shipbob_ops_weight, fbf_brand_oz_per_gmv, fbf_shipbob_cost_curve_*) are no longer read;
-- their weights were row sums over charge and refund lines and ran high on about half the orders.

with live_fbf_brands as (
    select
          brand_id
        , brand_name
        , faire_fulfillment_started_at
    from proj_fulfilled_by_faire.fulfillment_brands_live
    where is_on_fbf = true
        and faire_fulfillment_started_at is not null
),
latest_fbf_estimate as (
    select
          brand_order_token
        , fulfilled_by_faire_estimated_cost_minor
    from production.brand_order_estimated_shipping_costs
    qualify row_number() over (partition by brand_order_token order by version desc) = 1
),
brand_funded_free_shipping as (
    select distinct brand_order_id
    from production.brand_discounts
    where is_brand_funded
        and free_shipping
        and not coalesce(is_deleted, false)
),
order_flags as (
    select
          bo.id                                                                        as brand_order_id
        , bo.token                                                                     as brand_order_token
        , live.brand_id
        , live.brand_name
        , bo.created_at
        , bo.free_shipping
        , bo.is_faire_source
        , bo.original_brand_order_id is not null
            and bo.creation_reason in ('REPLACE_DAMAGED_OR_MISSING_ITEMS', 'ADMIN_CREATE_FAKE_REPLACEMENT_ORDER', 'ISSUE_REVERSAL')
                                                                                       as is_replacement
        , bo.fixed_brand_shipping_cost_cents
        , coalesce(bo.brand_shipping_subsidy_bps, 0)                                   as brand_shipping_subsidy_bps
        , coalesce(brand_funded.brand_order_id is not null
            or bo.free_shipping_reason = 'GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD', false)
                                                                                       as brand_covers_shipping
        , insider.brand_willingness_to_pay_bps
        , insider.brand_sales_minor
        , estimate.fulfilled_by_faire_estimated_cost_minor                             as fbf_estimate_minor
        , coalesce(ccr.brand_to_usd_rate, iff(bo.brand_currency = 'USD', 1.0, null))   as brand_to_usd_rate
    from production.brand_orders bo
        join live_fbf_brands live
            on live.brand_id = bo.brand_id
        join canonical.retailers retailer
            on retailer.id = bo.retailer_id
        left join production.brand_order_insider_info insider
            on insider.brand_order_id = bo.id
        left join latest_fbf_estimate estimate
            on estimate.brand_order_token = bo.token
        left join brand_funded_free_shipping brand_funded
            on brand_funded.brand_order_id = bo.id
        left join canonical_dependencies.brand_order_currency_conversion_rates ccr
            on ccr.brand_order_id = bo.id
    where bo.fulfilled_by = 'BRAND'
        and bo.created_at::date >= '2026-07-08'
        and bo.created_at >= live.faire_fulfillment_started_at
        and retailer.country = 'USA'
        and bo.state not in ('CANCELED', 'FAILED')
        and bo.shipped_at is not null
        and coalesce(ccr.brand_to_usd_rate, iff(bo.brand_currency = 'USD', 1.0, null)) is not null
),
-- one row per order + shipment; aggregating shipment_items first keeps a shipment-level SwF label from repeating
shipment_items_by_order_shipment as (
    select
          si.brand_order_id
        , si.shipment_id
        , sum(coalesce(si.partial_cost_brand_minor, 0))     as stored_partial_cost_minor
        , count_if(si.partial_cost_brand_minor is null)     as null_partial_cost_rows
    from production.shipment_items si
    group by 1, 2
),
shipment_inputs as (
    select
          items.brand_order_id
        , coalesce(shipment.fulfillment_method, iff(shipment.is_ship_with_faire, 'SHIP_WITH_FAIRE', 'SHIP_ON_YOUR_OWN'))
                                                            as fulfillment_method
        , coalesce(shipment.is_ship_with_faire, false)      as is_ship_with_faire
        , flags.brand_covers_shipping
        -- DbOrderShipment.customerAmount: SwF/3PB/FBF = covered cost shown less P&H; SOYO/AR = covered cost shown
        , case
            when shipment.covered_cost_shown_brand_minor is null then null
            when fulfillment_method in ('SHIP_WITH_FAIRE', 'THIRD_PARTY_BILLING', 'FULFILLED_BY_FAIRE')
                then shipment.covered_cost_shown_brand_minor - coalesce(shipment.packaging_and_handling_fee_brand_minor, 0)
            when fulfillment_method in ('SHIP_ON_YOUR_OWN', 'AUTO_REIMBURSEMENT')
                then shipment.covered_cost_shown_brand_minor
          end                                               as customer_amount_minor
        -- DbShipmentItem.toPayoutView exits early with both values = 0 when customerAmount is null
        , case
            when customer_amount_minor is null then 0
            when is_ship_with_faire and flags.brand_covers_shipping then 0
            when items.null_partial_cost_rows = 0 then items.stored_partial_cost_minor
            when fulfillment_method in ('SHIP_WITH_FAIRE', 'THIRD_PARTY_BILLING', 'FULFILLED_BY_FAIRE')
                then iff(flags.brand_covers_shipping, 0, coalesce(shipment.packaging_and_handling_fee_brand_minor, 0))
            when fulfillment_method in ('SHIP_ON_YOUR_OWN', 'AUTO_REIMBURSEMENT')
                then customer_amount_minor
                    + iff(flags.brand_covers_shipping, 0, coalesce(shipment.packaging_and_handling_fee_brand_minor, 0))
            else 0
          end                                               as brand_paid_payout_minor
        -- ordinary SwF: the negative payout element is the label excluding P&H; brand-funded SwF uses label + P&H
        , case
            when customer_amount_minor is null then 0
            when is_ship_with_faire and flags.brand_covers_shipping
                then customer_amount_minor + coalesce(shipment.packaging_and_handling_fee_brand_minor, 0)
            when is_ship_with_faire then customer_amount_minor
            else 0
          end                                               as swf_label_payout_minor
    from shipment_items_by_order_shipment items
        join shipping.shipments shipment
            on shipment.id = items.shipment_id
            and shipment.cancelled_at is null
        join order_flags flags
            on flags.brand_order_id = items.brand_order_id
),
shipment_rollup as (
    select
          brand_order_id
        , sum(brand_paid_payout_minor)                              as brand_paid_minor
        , sum(swf_label_payout_minor)                               as swf_label_minor
        , sum(brand_paid_payout_minor + swf_label_payout_minor)     as combined_shipping_minor
    from shipment_inputs
    group by 1
),
calculator_inputs as (
    select
          flags.*
        , rollup.brand_paid_minor
        , rollup.swf_label_minor
        , rollup.combined_shipping_minor
        , round(flags.brand_sales_minor * flags.brand_willingness_to_pay_bps / 10000.0, 0)   as partner_wtp_cap_minor
        , least(flags.fbf_estimate_minor, rollup.combined_shipping_minor)                   as fbf_reimbursement_minor
        -- calculateBrandShippingSubsidies uses the fixed allowance when present, even if $E later wins the branch
        , case
            when flags.brand_shipping_subsidy_bps = 0 then 0
            when flags.fixed_brand_shipping_cost_cents is not null
                then round(flags.fixed_brand_shipping_cost_cents * flags.brand_shipping_subsidy_bps / 10000.0, 0)
            else round(rollup.combined_shipping_minor * flags.brand_shipping_subsidy_bps / 10000.0, 0)
          end                                                                               as brand_shipping_subsidy_minor
    from order_flags flags
        join shipment_rollup rollup
            on rollup.brand_order_id = flags.brand_order_id
),
routed as (
    select
          brand_order_token
        , brand_name
        , created_at
        , brand_to_usd_rate
        , combined_shipping_minor
        , fbf_estimate_minor
        , case
            when brand_willingness_to_pay_bps is not null then '1_PARTNER_WTP'
            when brand_covers_shipping then '2_BRAND_FUNDED_FREE_SHIPPING'
            when fbf_reimbursement_minor is not null then '3_FBF_REIMBURSEMENT'
            when fixed_brand_shipping_cost_cents is not null then '4_FIXED_SHIPPING'
            else '5_DEFAULT_REIMBURSEMENT'
          end                                                                           as payout_branch
        -- economic burden derived from payout inputs; retailer-paid shipping is a separate order cash flow
        , case
            when brand_willingness_to_pay_bps is not null
                then iff(partner_wtp_cap_minor is null, null, least(combined_shipping_minor, partner_wtp_cap_minor))
            when brand_covers_shipping then combined_shipping_minor
            when fbf_reimbursement_minor is not null
                then combined_shipping_minor - fbf_reimbursement_minor + brand_shipping_subsidy_minor
            when fixed_brand_shipping_cost_cents is not null
                then combined_shipping_minor - fixed_brand_shipping_cost_cents + brand_shipping_subsidy_minor
            else brand_shipping_subsidy_minor
          end                                                                           as economic_brand_burden_minor
    from calculator_inputs
),
payer as (
    select
          r.brand_order_token
        , bo2.id                                                                    as brand_order_id
        , bo2.order_id
        , bo2.brand_id
        , r.brand_name
        , r.created_at
        , bo2.shipped_at
        , r.payout_branch
        , round(r.combined_shipping_minor * r.brand_to_usd_rate / 100.0, 2)         as x_usd
        , round(r.fbf_estimate_minor * r.brand_to_usd_rate / 100.0, 2)              as e_usd
        , round(r.economic_brand_burden_minor * r.brand_to_usd_rate / 100.0, 2)     as brand_usd
        , round(coalesce(v.retailer_cost_usd, 0), 2)::float                         as retailer_usd
        , g.total_gmv_dollars                                                       as fbb_gmv_usd
    from routed r
        join production.brand_orders bo2
            on bo2.token = r.brand_order_token
        join etl.brand_order_lifecycle g
            on g.brand_order_token = r.brand_order_token
        left join canonical.brand_order_shipping_v2 v
            on v.id = bo2.id
),
-- split = check-3 order with a same-brand FbF sibling on the same retailer order that was not cancelled
split_pairs as (
    select
          p.brand_order_token                   as fbb_token
        , p.brand_order_id                      as fbb_id
        , p.created_at
        , o.token                               as fbf_token
        , p.brand_name
        , p.x_usd
        , p.brand_usd
        , p.fbb_gmv_usd
    from payer p
        join production.brand_orders bo
            on bo.token = p.brand_order_token
        join production.brand_orders o
            on o.order_id = bo.order_id
            and o.brand_id = bo.brand_id
            and o.token <> bo.token
            and o.fulfilled_by = 'FAIRE'
            and o.state not in ('CANCELED', 'FAILED')
    where p.payout_branch = '3_FBF_REIMBURSEMENT'
),
-- etl.fulfillment_ops_shipment is TRANSACTION grain, not package grain: a parcel appears once per charge, refund or
-- rebill line (39k of 65k FbF orders have more rows than tracking ids). Weight is therefore taken once per tracking
-- id where one exists and cost is the net of all lines on the order; a refunded parcel nets to zero or below and
-- falls through to the next cost source. From the week of 2026-08-31 most lines carry NO tracking id (the provisional
-- charge and its refund sit on the voided label, only the rebill keeps one), so settlement and cost are judged per
-- order over every line, not per tracking id.
-- BILLING LINES: the S3 feed (etl.fulfillment_ops_shipment) plus the latest ShipBob billing export loaded to
-- _temp.fbf_shipbob_billing_export_latest, which runs ahead of the S3 upload and also carries lines the upload
-- missed. The same line appears in both, so keep one copy per (order, tracking id, line type, second, amount), taking
-- the feed's row for its attributes when both have it.
billing_lines_raw as (
    select 1 as src, store_order_id, nullif(tracking_id, '') as tracking_id, transaction_type, transaction_status, transaction_date,
           original_invoice, billable_weight_oz, zone_used, final_carrier_pickup_timestamp
    from etl.fulfillment_ops_shipment
    where store_order_id like 'bo_%'
    union all
    select 2, store_order_id, nullif(tracking_id, ''), upper(transaction_type), upper(transaction_status), transaction_date,
           original_invoice, billable_weight_oz, zone_used, final_carrier_pickup_timestamp
    from _temp.fbf_shipbob_billing_export_latest
    where store_order_id like 'bo_%'
),
billing_lines as (
    select *
    from billing_lines_raw
    qualify row_number() over (
        partition by store_order_id, tracking_id, coalesce(transaction_type, ''), date_trunc('second', transaction_date), round(coalesce(original_invoice, 0), 2)
        order by src) = 1
),
-- SETTLED: ShipBob posts a provisional charge first (about 2x contract on light FedEx parcels), then a few days after
-- pickup a REFUND of it and a charge at the contract rate. A parcel's cost is final once a REFUND line exists, or once
-- its first charge is older than 21 days at the latest transaction date across both sources with no pending line
-- (the reversal lands 7.6 days after the first charge on average, 12 at the 90th percentile; the first charge itself
-- can post weeks after pickup, so pickup age is the wrong clock). Unsettled orders still carry the provisional charge, so they are not
-- used as K (the sibling's cost) and the order waits. Judged per ORDER over every line, tracking id or not: a refund
-- with no tracking id still proves the reversal, and the pending rebill it pairs with is already the contract rate.
feed_asof as (
    select max(transaction_date) as asof from billing_lines
),
sibling_billed_orders as (
    select
          f.store_order_id                                                            as brand_order_token
        , sum(f.original_invoice)                                                     as net_invoice
        , max(f.zone_used)                                                            as zone
        , max(f.billable_weight_oz)                                                   as max_line_oz
        , iff(count_if(f.transaction_type = 'REFUND') > 0
              or (count_if(f.transaction_status ilike '%PENDING%') = 0
                  and datediff(day, min(iff(f.transaction_type = 'CHARGE', f.transaction_date, null)), a.asof) > 21), 1, 0)
                                                                                      as settled
    from billing_lines f
        cross join feed_asof a
    group by 1, a.asof
),
-- Weight once per parcel where a tracking id exists (a parcel appears once per charge, refund or rebill line). An
-- order with no tracking id on any line counts as one parcel at its largest line weight.
sibling_parcel_lines as (
    select
          store_order_id                                                              as brand_order_token
        , tracking_id
        , max(billable_weight_oz)                                                     as billable_oz
    from billing_lines
    where tracking_id is not null
    group by 1, 2
),
sibling_parcel_weights as (
    select
          brand_order_token
        , count(*)                                                                    as pkgs
        , sum(billable_oz)                                                            as billable_oz
    from sibling_parcel_lines
    group by 1
),
sibling_billed as (
    select
          o.brand_order_token
        , coalesce(w.pkgs, 1)                                                         as pkgs
        , coalesce(w.billable_oz, o.max_line_oz)::float                               as billable_oz
        , o.net_invoice::float                                                        as ops_cost
        , o.zone
        , o.settled = 1                                                               as is_settled
    from sibling_billed_orders o
        left join sibling_parcel_weights w
            on w.brand_order_token = o.brand_order_token
),
-- Weight: etl.fulfillment_ops_shipment, else the export. Cost: etl.fulfillment_ops_shipment only. A sibling is priced
-- only when both are above zero. pkgs follows the weight source. One row per sibling token.
sibling_tokens as (
    select brand_order_token from sibling_billed
    union
    select brand_order_token from _temp.fbf_shipbob_ops_export_latest
),
sibling_parcels as (
    select
          t.brand_order_token
        , iff(b.billable_oz > 0, b.pkgs, e.pkgs)                                      as pkgs
        , coalesce(iff(b.billable_oz > 0, b.billable_oz, null), iff(e.billable_oz > 0, e.billable_oz, null))
                                                                                      as billable_oz
        , iff(b.is_settled and b.ops_cost > 0, b.ops_cost, null)                      as ops_cost
        , coalesce(b.zone, try_to_number(e.zone))                                     as zone
    from sibling_tokens t
        left join sibling_billed b
            on b.brand_order_token = t.brand_order_token
        left join _temp.fbf_shipbob_ops_export_latest e
            on e.brand_order_token = t.brand_order_token
),
-- Brand box weight (step 3). Per FbB order, sum the fitted scale weight of its shipped items; items with no fitted
-- weight are priced by their value x the brand's clean oz-per-dollar rate. Cancelled lines never left the brand.
fbb_items as (
    select
          oi.brand_order_id
        , sum(iff(sw.weight_oz is not null, oi.quantity * sw.weight_oz, 0))           as sku_oz
        , sum(iff(sw.weight_oz is null, oi.quantity * oi.price_cents / 100.0, 0))     as unfitted_value_usd
        , count_if(sw.weight_oz is null)                                              as items_without_weight
        , count_if(sw.weight_oz is not null)                                          as items_with_weight
    from production.order_items oi
        join order_flags f
            on f.brand_order_id = oi.brand_order_id
        left join _temp.fbf_sku_weights_v2 sw
            on sw.product_option_id = oi.product_option_id
    where oi.state <> 'CANCELED'
        and coalesce(oi.quantity, 0) > 0
    group by 1
),
pooled_oz_rate as (
    select median(oz_per_gmv) as oz_per_gmv
    from _temp.fbf_brand_oz_per_gmv_v2
    where n_orders >= 10
),
-- Patch per order, only where the FbF sibling has a usable weight and shipping fee
priced_pairs as (
    select
          sp.fbb_token
        , sp.fbf_token
        , sp.brand_name
        , sp.created_at
        , sp.x_usd
        , sp.brand_usd
        , sp.fbb_gmv_usd
        , w.billable_oz                                                                             as fbf_oz
        , w.ops_cost                                                                                as k_usd
        , w.zone                                                                                    as fbf_zone
        , coalesce(iff(bg.n_orders >= 10, bg.oz_per_gmv, null), pooled.oz_per_gmv)                  as rate_oz_per_usd
        , case
            when pk.packaging_oz is null or pk.billable_ratio is null or fi.items_with_weight = 0 then 'gmv rate'
            when fi.items_without_weight = 0 then 'sku weights'
            else 'mixed'
          end                                                                                       as brand_box_method
        -- fitted items: scale weight + packaging, scaled to billable; unfitted items: their value x the brand rate
        , case brand_box_method
            when 'gmv rate' then sp.fbb_gmv_usd * rate_oz_per_usd
            when 'sku weights' then (fi.sku_oz + pk.packaging_oz) * pk.billable_ratio
            else (fi.sku_oz + pk.packaging_oz) * pk.billable_ratio + least(fi.unfitted_value_usd, sp.fbb_gmv_usd) * rate_oz_per_usd
          end                                                                                       as fbb_oz
        , sp.fbb_gmv_usd / nullif(sum(sp.fbb_gmv_usd) over (partition by sp.fbf_token), 0)          as gmv_share
    from split_pairs sp
        join sibling_parcels w
            on w.brand_order_token = sp.fbf_token
        left join fbb_items fi
            on fi.brand_order_id = sp.fbb_id
        left join _temp.fbf_brand_packaging_v2 pk
            on pk.brand_name = sp.brand_name
        left join _temp.fbf_brand_oz_per_gmv_v2 bg
            on bg.brand_name = sp.brand_name
        cross join pooled_oz_rate pooled
    where sp.fbb_gmv_usd > 0
        and w.billable_oz > 0
        and w.ops_cost > 0
),
-- when an FbB order has several invoiced FbF siblings, price against one of them, the costliest, so every
-- pricing field on the row describes the same parcel
one_per_fbb as (
    select
          fbb_token
        , fbf_token
        , brand_name
        , fbf_oz
        , fbb_oz
        , brand_box_method
        , fbf_zone
        -- one curve, fit on settled parcels; the version tag names the fit so a refit can be told apart later
        , 'settled_v2'                                          as curve_version
        , fbf_oz + fbb_oz                                       as combined_oz
        , least(17, greatest(1, ceil((fbf_oz + fbb_oz) / 100.0)))
                                                                as bucket
        , x_usd
        , brand_usd
        , k_usd
        , coalesce(gmv_share, 1)                                as gmv_share
    from priced_pairs
    qualify row_number() over (partition by fbb_token order by k_usd desc, fbf_token) = 1
),
brand_box_history as (
    select
          l.brand_name
        , w.billable_oz
        , w.pkgs
    from _temp.fbf_shipbob_ops_weight_v2 w
        join production.brand_orders b2
            on b2.token = w.brand_order_token
        join proj_fulfilled_by_faire.fulfillment_brands_live l
            on l.brand_id = b2.brand_id
    where b2.fulfilled_by = 'FAIRE'
        and w.billable_oz > 0
        and w.ops_cost > 0
        and w.settled = 1
),
box_lookup as (
    select
          o.fbb_token
        , count_if(abs(h.billable_oz - o.combined_oz) <= 5)                     as n_within_5oz
        , count_if(abs(h.billable_oz - o.combined_oz) <= 5 and h.pkgs = 1)      as n_one_box_within_5oz
        , count_if(abs(h.billable_oz - o.combined_oz) <= 50)                    as n_within_50oz
        , count_if(abs(h.billable_oz - o.combined_oz) <= 50 and h.pkgs = 1)     as n_one_box_within_50oz
    from one_per_fbb o
        left join brand_box_history h
            on h.brand_name = o.brand_name
    group by 1
),
patch_per_order as (
    select
          o.fbb_token
        , o.fbf_token
        , o.fbf_oz
        , o.fbb_oz
        , o.combined_oz
        , o.k_usd
        , o.gmv_share
        , o.brand_box_method
        , o.curve_version
        , case
            when b.n_within_5oz > 0 then 'brand within 5 oz'
            when b.n_within_50oz > 0 then 'brand within 50 oz'
            else 'no brand history'
          end                                                                       as lookup_tier
        , case
            when b.n_within_5oz > 0 then b.n_one_box_within_5oz * 2 > b.n_within_5oz
            when b.n_within_50oz > 0 then b.n_one_box_within_50oz * 2 > b.n_within_50oz
            else false
          end                                                                       as is_single_parcel
        -- Y = curve at the combined bucket, times the zone multiplier of the sibling's lane (1.0 when the zone is unknown)
        , iff(is_single_parcel, cv.cost_single_parcel, cv.cost_median) * coalesce(zm.mult, 1.0)
                                                                                    as y_combined_box_usd
        , greatest(0, y_combined_box_usd - o.k_usd) * o.gmv_share                   as residual_e_usd
    from one_per_fbb o
        join box_lookup b
            on b.fbb_token = o.fbb_token
        join _temp.fbf_shipbob_cost_curve_v2 cv
            on cv.curve_version = o.curve_version
            and cv.bkt = o.bucket
        left join _temp.fbf_shipbob_zone_mult_v2 zm
            on zm.curve_version = o.curve_version
            and zm.zone = o.fbf_zone
),
split_flag as (
    select
          fbb_token
        , max(fbf_token)    as fbf_token
    from split_pairs
    group by 1
),
base as (
    select
          p.*
        , s.fbb_token is not null                                                   as is_split
        , coalesce(e.fbf_token, s.fbf_token)                                        as fbf_sibling_token
        , e.lookup_tier
        , iff(e.fbb_token is not null, iff(e.is_single_parcel, 'single-parcel', 'median'), null)
                                                                                    as curve_used
        , e.brand_box_method
        , e.curve_version
        , e.fbf_oz
        , e.fbb_oz
        , e.combined_oz
        , e.k_usd
        , e.y_combined_box_usd
        , e.residual_e_usd
        , case
            when not is_split then null
            when e.fbb_token is not null then 'modelled'
            else 'no sibling data'
          end                                                                       as patch_method
        -- modelled = re-run the payout with the residual in place of $E. No sibling data = left null on purpose.
        -- Rounded once here so brand/Faire patch columns below add up exactly to the stored shift.
        , iff(e.fbb_token is not null
            , round(greatest(0, p.x_usd - e.residual_e_usd) - p.brand_usd, 2)
            , null)                                                                 as patch_shift_usd
    from payer p
        left join split_flag s
            on s.fbb_token = p.brand_order_token
        left join patch_per_order e
            on e.fbb_token = p.brand_order_token
)

select
      brand_order_id                                                                as id
    , brand_order_token
    , order_id
    , brand_id
    , brand_name
    , created_at
    , shipped_at
    , date_trunc('week', created_at)::date                                          as week_start_date
    , payout_branch
    , is_split
    , fbf_sibling_token
    , round(fbb_gmv_usd, 2)::float                                                  as fbb_gmv_usd
    , x_usd                                                                         as carrier_bill_usd
    , e_usd                                                                         as estimate_standalone_usd
    , retailer_usd                                                                  as retailer_paid_usd
    , brand_usd                                                                     as brand_paid_today_usd
    , round(x_usd - brand_usd - retailer_usd, 2)                                    as faire_net_today_usd
    , iff(payout_branch = '3_FBF_REIMBURSEMENT', least(x_usd, coalesce(e_usd, 0)), null)
                                                                                    as faire_reimbursed_today_usd
    , patch_method
    , lookup_tier
    , curve_used
    , brand_box_method
    , curve_version
    , round(fbf_oz / 16, 2)::float                                                  as faire_box_lb
    , round(fbb_oz / 16, 2)::float                                                  as brand_box_lb_imputed
    , round(combined_oz / 16, 2)::float                                             as combined_weight_lb
    , round(y_combined_box_usd, 2)::float                                           as combined_box_cost_usd
    , round(k_usd, 2)::float                                                        as faire_sibling_cost_usd
    , round(residual_e_usd, 2)::float                                               as estimate_residual_usd
    , patch_shift_usd
    -- split orders without sibling data stay null here so patch rollups cover modelled orders only
    , iff(is_split and patch_shift_usd is null, null
        , round(brand_usd + coalesce(patch_shift_usd, 0), 2))                       as brand_paid_patch_usd
    , iff(is_split and patch_shift_usd is null, null
        , round(x_usd - brand_usd - retailer_usd - coalesce(patch_shift_usd, 0), 2)) as faire_net_patch_usd
    , current_timestamp()                                                           as computed_at
from base
