-- owner: alexandra.cerf@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 0 3 * * *
-- dag_args: {"start_date": datetime(2026, 12, 10, 3), "catchup": False, "max_active_runs": 1}
-- data_checks: checks/faire_source_flag_present.check.sql
-- dependency: ext:codeless_proj_fulfilled_by_faire_fulfillment_brands_live.rebuild {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:canonical_brands.summary {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:canonical_brands.snapshot_finances {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:canonical_brand_orders.summary {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:canonical_retailers.summary {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:brand_standards_daily_report.damaged_missing_task_group.summary {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:fulfillment_ops_cost_ingestion.transform_shipment {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}

-- Codeless ETL for Fulfilled by Faire brand order information
-- Includes order details, fulfillment status, defects, and business flags
-- Table: proj_fulfilled_by_faire.fbf_brand_orders

with fbf_brand_orders as (
  -- Base CTE: Get all brand orders that are fulfilled by Faire
  -- Note: Using QUALIFY to handle edge case where multiple FBF records might exist (shouldn't happen but defensive)
  -- Takes the most recent FBF record if duplicates exist
  select
      bo.id as brand_order_id
    , bo.token as brand_order_token
    , bo.order_id
    , bo.retailer_id
    , bo.brand_id
    , bo.created_at as brand_order_created_at
    , bo.state
    , bo.ranks['is_retailer_brand_first_confirmed']::boolean as is_first_for_retailer_brand_confirmed
    , bo.gmv_usd
    , bo.first_at_by_state['CONFIRMED']::timestamp as confirmed_at
    , bo.first_at_by_state['DELIVERED']::timestamp as delivered_at
    , bo_prod.original_estimated_delivery_date_upper_bound as max_delivery_estimate_at_order
    -- Use brand_orders.is_faire_source, not fbfd.benefits_type: when shipping moves to the
    -- brand and back, backend recreates the details row as FULFILLED_BY_FAIRE_NO_BENEFITS.
    -- Left null when the production row is missing so order_type shows 'unknown' and the
    -- faire_source_flag_present check fails, instead of silently labeling the order 'fbf'
    , bo_prod.is_faire_source
    -- Same source as first_faire_source_order, so the timestamp equality compares one column
    , bo_prod.created_at as prod_brand_order_created_at
    , fbfd.start_fulfillment_at
    , fbfd.started_fulfillment_at
  from analytics.canonical.brand_orders bo
  inner join analytics.production.fulfilled_by_faire_details fbfd
    on bo.id = fbfd.brand_order_id
  left join analytics.production.brand_orders bo_prod
    on bo.id = bo_prod.id
  where bo.created_at >= '2025-01-23'::date
  qualify row_number() over (partition by bo.id order by fbfd.created_at desc) = 1
)

, order_info as (
  -- Get order-level information (filtered to only FBF orders for performance)
  select
      o.id as order_id
    , o.token as order_token
    , o.created_at as order_created_at
    , o.platform
    , o.retailer_id
  from analytics.production.orders o
  where o.id in (select order_id from fbf_brand_orders)
)

, retailer_info as (
  -- Get retailer information (filtered to only FBF retailers for performance)
  select
      r.id as retailer_id
    , r.token as retailer_token
    , r.name as retailer_name
  from analytics.canonical.retailers r
  where r.id in (select retailer_id from fbf_brand_orders)
)

, brand_info as (
  -- Get brand information (filtered to only FBF brands for performance)
  select
      b.id as brand_id
    , b.token as brand_token
    , b.name as brand_name
  from analytics.canonical.brands b
  where b.id in (select brand_id from fbf_brand_orders)
)

, multi_brand_flag as (
  -- Identify multi-brand orders (orders with > 1 brand)
  select
      order_id
    , count(distinct brand_id) as num_brands_in_order
  from fbf_brand_orders
  group by order_id
)

, first_faire_source_order as (
  -- Identify first Faire Source order per retailer
  -- Reads all brand orders, not just fbf_brand_orders: a retailer's first Faire Source
  -- order may have been shipped by the brand and so is not in this table
  -- Using exact timestamp comparison - if multiple brand orders in same order have same timestamp, both are flagged as first
  select
      retailer_id
    , min(created_at) as first_faire_source_order_at
  from analytics.production.brand_orders
  where is_faire_source
    and retailer_id in (select retailer_id from fbf_brand_orders)
  group by retailer_id
)

, damaged_missing_flags as (
  -- Get damaged/missing flags from summary table
  -- Note: This table is a daily snapshot (one row per brand_order_id per ds)
  -- We need to get the latest snapshot per brand_order_id to avoid duplicates
  -- This table may not have records for all brand orders (handled with LEFT JOIN)
  select
      brand_order_id
    , case
        when missing_items > 0 and missing_items < total_items then 1
        else 0
      end as is_partially_missing
    , case
        when missing_items = total_items and total_items > 0 then 1
        else 0
      end as is_fully_missing
    , case
        when damaged_items > 0 then 1
        else 0
      end as has_damaged
  from analytics.etl_datascience.brand_standards_daily_report_damaged_missing_summary
  where brand_order_id in (select brand_order_id from fbf_brand_orders)
  qualify row_number() over (partition by brand_order_id order by ds desc nulls last) = 1
)

, late_shipment_flags as (
  -- Identify late shipments at brand order level
  -- A brand order is late if delivered after max delivery estimate OR not delivered but estimate has passed
  -- Uses Shipbob delivered_date if available, otherwise falls back to canonical delivered_at
  select
      fbo.brand_order_id
    , case
        -- Delivered late: delivered after max delivery estimate
        when coalesce(sb_delivered.fully_delivered_at_sb, fbo.delivered_at) is not null
          and coalesce(sb_delivered.fully_delivered_at_sb, fbo.delivered_at)::date > fbo.max_delivery_estimate_at_order::date
          then 1
        -- Not delivered yet but estimate has passed
        when coalesce(sb_delivered.fully_delivered_at_sb, fbo.delivered_at) is null
          and current_date() > fbo.max_delivery_estimate_at_order::date
          then 1
        else 0
      end as is_late
  from fbf_brand_orders fbo
  left join (
    select
        lower(concat('bo_', ffs.store_order_id)) as brand_order_token
      , max(ffs.delivered_date) as fully_delivered_at_sb
    from analytics.etl.fulfillment_ops_shipment ffs
    group by lower(concat('bo_', ffs.store_order_id))
  ) sb_delivered
    on fbo.brand_order_token = sb_delivered.brand_order_token
  where fbo.max_delivery_estimate_at_order is not null
)

, shipment_info_sb as (
  -- Get shipment timing and count information from Shipbob data (more trustworthy for FBF orders)
  -- Note: An order could have multiple shipments (handled with aggregation)
  -- Edge case: Orders with no Shipbob shipment records will have NULL timestamps and 0 count (handled with COALESCE)
  -- Shipments are linked to brand orders via store_order_id: lower(concat('bo_', store_order_id)) = brand_order_token
  -- Using LABEL_GENERATION_TIMESTAMP for first/last shipment timing (when shipping label was generated)
  -- This is more reliable than ORDER_INSERT_TIMESTAMP which can be NULL
  -- DELIVERED_DATE is the most accurate delivery timestamp from Shipbob
  select
      lower(concat('bo_', ffs.store_order_id)) as brand_order_token
    , count(distinct ffs.order_id) as num_shipments_sb
    , min(ffs.label_generation_timestamp) as first_shipment_at_sb
    , max(ffs.label_generation_timestamp) as last_shipment_at_sb
    , max(ffs.delivered_date) as fully_delivered_at_sb
  from analytics.etl.fulfillment_ops_shipment ffs
  where lower(concat('bo_', ffs.store_order_id)) in (select brand_order_token from fbf_brand_orders)
  group by lower(concat('bo_', ffs.store_order_id))
)

, historical_brand_minimums as (
  -- Get brand minimums from BEFORE brands went live on FBF
  -- Brand minimums were overridden to $100 when they went live on Faire Source
  -- Look at brand_finances snapshot from 30 days BEFORE go-live date
  select
      b.id as brand_id
    , fbl.faire_fulfillment_started_at as fbf_go_live_date
    , bf.first_order_minimum_usd as historical_first_order_minimum
    , bf.reorder_minimum_usd as historical_reorder_minimum
    , bf.ds as snapshot_date
  from analytics.proj_fulfilled_by_faire.fulfillment_brands_live fbl
  join analytics.production.brands b
    on b.token = fbl.brand_token
  left join analytics.canonical_snapshots.brand_finances bf
    on bf.id = b.id
    and bf.ds = dateadd(day, -30, fbl.faire_fulfillment_started_at)::date
)

, historical_brand_minimum_check as (
  -- Check if order value is less than historical brand minimum
  -- Uses reorder minimum if retailer has ordered from brand before, otherwise first order minimum
  -- Edge case: NULL minimums are handled with COALESCE to 0
  -- Note: Uses historical minimums from 30 days BEFORE brand went live (not current minimums)
  select
      fbo.brand_order_id
    , fbo.brand_id
    , fbo.retailer_id
    , fbo.gmv_usd
    , hbm.historical_first_order_minimum
    , hbm.historical_reorder_minimum
    , case
        when fbo.is_first_for_retailer_brand_confirmed = true
          and fbo.gmv_usd < coalesce(hbm.historical_first_order_minimum, 0) then 1
        when fbo.is_first_for_retailer_brand_confirmed = false
          and fbo.gmv_usd < coalesce(hbm.historical_reorder_minimum, hbm.historical_first_order_minimum, 0) then 1
        else 0
      end as is_less_than_historical_brand_minimum
  from fbf_brand_orders fbo
  left join historical_brand_minimums hbm
    on fbo.brand_id = hbm.brand_id
)

select
    fbo.brand_order_id
  , fbo.brand_order_token
  , fbo.order_id
  , oi.order_token
  , fbo.retailer_id
  , ri.retailer_token
  , ri.retailer_name
  , fbo.brand_id
  , bi.brand_token
  , bi.brand_name
  , fbo.brand_order_created_at
  , oi.order_created_at
  , fbo.state
  , case
      when fbo.is_faire_source then 'faire_source'
      when not fbo.is_faire_source then 'fbf'
      else 'unknown'
    end as order_type
  , case
      -- Using exact timestamp comparison - if multiple brand orders in same order have same timestamp, both are flagged as first
      when ffo.first_faire_source_order_at = fbo.prod_brand_order_created_at
        and fbo.is_faire_source then 1
      else 0
    end as is_first_faire_source_order
  , case
      when fbo.is_first_for_retailer_brand_confirmed = true then 1
      else 0
    end as is_discovery_order
  , case
      when mb.num_brands_in_order > 1 then 1
      else 0
    end as is_multi_brand_order
  , coalesce(dm.is_partially_missing, 0) as is_partially_missing
  , coalesce(dm.has_damaged, 0) as has_damaged
  , coalesce(dm.is_fully_missing, 0) as is_fully_missing
  , coalesce(bm_check.is_less_than_historical_brand_minimum, 0) as is_less_than_historical_brand_minimum
  , oi.platform
  , coalesce(ls.is_late, 0) as is_late
  , fbo.gmv_usd
  , fbo.start_fulfillment_at
  , fbo.started_fulfillment_at
  , coalesce(si_sb.num_shipments_sb, 0) as num_shipments_sb
  , si_sb.first_shipment_at_sb
  , si_sb.last_shipment_at_sb
  , fbo.confirmed_at
  , fbo.delivered_at
  , fbo.max_delivery_estimate_at_order
  , si_sb.fully_delivered_at_sb
from fbf_brand_orders fbo
inner join order_info oi
  on fbo.order_id = oi.order_id
inner join retailer_info ri
  on fbo.retailer_id = ri.retailer_id
inner join brand_info bi
  on fbo.brand_id = bi.brand_id
left join multi_brand_flag mb
  on fbo.order_id = mb.order_id
left join first_faire_source_order ffo
  on fbo.retailer_id = ffo.retailer_id
left join damaged_missing_flags dm
  on fbo.brand_order_id = dm.brand_order_id
left join late_shipment_flags ls
  on fbo.brand_order_id = ls.brand_order_id
left join shipment_info_sb si_sb
  on fbo.brand_order_token = si_sb.brand_order_token
left join historical_brand_minimum_check bm_check
  on fbo.brand_order_id = bm_check.brand_order_id
order by fbo.brand_order_created_at desc
