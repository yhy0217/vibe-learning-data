-- owner: alexandra.cerf@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 1day
-- dag_args: {"start_date": datetime(2026, 12, 7, 0), "catchup": False, "max_active_runs": 1}
-- dependency: xdep:canonical.canonical_brands.summary {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: xdep:canonical.canonical_brand_orders.summary {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}

-- Active FbF brands using simplified fulfillment status from production.brands
-- Replaces the old join-based approach with direct status field lookup

with brand_fulfillment_status as (
    -- Get current FbF enrollment status for all brands
    -- Join production.brands (for FbF status) with canonical.brands (for first order date)
    select
        pb.id as brand_id
      , cb.name as brand_name
      , cb.token as brand_token
      , cb.first_confirmed_brand_order_at
      , pb.fulfilled_by_faire_status as current_fulfilled_by_faire_status
      , pb.fulfilled_by_faire_status_updated_at
      , startswith(pb.fulfilled_by_faire_status, 'ENROLLED_WITH') as is_on_fbf
      , startswith(pb.fulfilled_by_faire_status, 'ENROLLED_WITH_BENEFITS_') as is_on_faire_source
      , case
            when startswith(pb.fulfilled_by_faire_status, 'ENROLLED_WITH_BENEFITS_')
                then 'active'
            when startswith(pb.fulfilled_by_faire_status, 'ENROLLED_WITHOUT_BENEFITS_')
                then 'active_fbf_only'
            when pb.fulfilled_by_faire_status = 'NOT_ENROLLED'
                and pb.fulfilled_by_faire_status_updated_at is not null
                then 'churned'
            else null
        end as fulfilled_by_faire_lifecycle_status
    from analytics.production.brands pb
    join analytics.canonical.brands cb
        on pb.id = cb.id
    where pb.fulfilled_by_faire_status is not null
)

, brand_order_metrics as (
    -- Calculate order counts and GMV for FbF brands
    select
        cbo.brand_id
      , min(fbfd.created_at) as faire_fulfillment_started_at
      , greatest('2025-10-15 14:10:11'::timestamp, min(fbfd.created_at)) as faire_source_started_at
      , max(cbo.created_at) as most_recent_fbf_order_created_at
      , count(cbo.order_id) as count_orders
      , sum(cbo.gmv_usd) as total_gmv_usd
    from analytics.canonical.brand_orders cbo
    join analytics.production.fulfilled_by_faire_details fbfd
        on fbfd.brand_order_id = cbo.id
    where cbo.created_at >= '2025-01-01' -- FbF launched in 2025
    group by 1
)

select
    bfs.brand_id
  , bfs.brand_name
  , bfs.brand_token
  , bom.faire_fulfillment_started_at
  , bom.faire_source_started_at
  , bfs.first_confirmed_brand_order_at
  , bom.most_recent_fbf_order_created_at
  , coalesce(bom.count_orders, 0) as count_orders
  , coalesce(bom.total_gmv_usd, 0) as total_gmv_usd
  , bfs.current_fulfilled_by_faire_status
  , bfs.fulfilled_by_faire_status_updated_at
  , bfs.is_on_fbf
  , bfs.is_on_faire_source
  , bfs.fulfilled_by_faire_lifecycle_status
from brand_fulfillment_status bfs
left join brand_order_metrics bom
    on bfs.brand_id = bom.brand_id
where bfs.fulfilled_by_faire_lifecycle_status is not null -- Only include brands with FbF history
