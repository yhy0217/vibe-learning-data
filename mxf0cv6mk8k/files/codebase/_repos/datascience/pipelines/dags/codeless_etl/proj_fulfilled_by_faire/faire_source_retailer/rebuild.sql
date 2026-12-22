-- owner: alexandra.cerf@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 1day
-- dag_args: {"start_date": datetime(2026, 12, 10, 0), "catchup": False, "max_active_runs": 1}
-- dependency: ext:codeless_proj_fulfilled_by_faire_retailer_faire_source_access_log.rebuild {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:canonical_brand_orders.summary {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:canonical_orders.summary {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:canonical_retailers.summary {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}

-- Faire Source Retailer Access and Orders Analysis.
-- This table is one row per retailer that has ever had Faire Source access.
-- Access windows are sourced from retailer_faire_source_access_log so the
-- eligibility logic stays consistent across Insider and non-Insider access.

with retailer_access as (
  select
      retailer_id
    , retailer_token
    , retailer_state
    , access_type
    , faire_source_access_start_at as original_faire_source_access_at
  from analytics.proj_fulfilled_by_faire.retailer_faire_source_access_log
  qualify row_number() over (
    partition by retailer_id
    order by faire_source_access_start_at, access_period_number
  ) = 1
)

, retailer_current_access as (
  -- A retailer can have multiple historical or overlapping access windows.
  -- `has_current_access` is already window-level current-state, so roll up
  -- whether any access window is active now rather than taking the latest row.
  select
      retailer_id
    , max(has_current_access) as current_faire_source_access
  from analytics.proj_fulfilled_by_faire.retailer_faire_source_access_log
  group by retailer_id
)

, faire_source_orders as (
  -- Count Faire Source orders and GMV for retailers with access
  -- Use brand_orders.is_faire_source, not fulfilled_by_faire_details: backend deletes
  -- the details row when shipping moves to the brand, but the order is still Faire Source
  select
      o.retailer_id
    , min(o.created_at) as first_faire_source_order_at
    , count(distinct o.id) as num_faire_source_orders
    , sum(bo.gmv_usd) as faire_source_gmv_usd
  from analytics.canonical.orders o
  join analytics.canonical.brand_orders bo
    on o.id = bo.order_id
  join analytics.production.brand_orders pbo
    on bo.id = pbo.id
  where pbo.is_faire_source
    and o.created_at >= '2024-10-15'::date
  group by o.retailer_id
)

select
    ra.retailer_id
  , ra.retailer_token
  , r.name as retailer_name
  , ra.retailer_state
  , ra.access_type
  , ra.original_faire_source_access_at
  , fso.first_faire_source_order_at
  , coalesce(fso.num_faire_source_orders, 0) as num_faire_source_orders
  , coalesce(fso.faire_source_gmv_usd, 0) as faire_source_gmv_usd
  , rca.current_faire_source_access
from retailer_access ra
join analytics.canonical.retailers r
  on ra.retailer_id = r.id
join retailer_current_access rca
  on ra.retailer_id = rca.retailer_id
left join faire_source_orders fso
  on ra.retailer_id = fso.retailer_id
order by ra.original_faire_source_access_at, ra.retailer_id
