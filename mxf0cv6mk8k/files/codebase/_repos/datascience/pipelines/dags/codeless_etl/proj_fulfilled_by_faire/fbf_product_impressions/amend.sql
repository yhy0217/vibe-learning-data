-- owner: alexandra.cerf@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 1day
-- dag_args: {"start_date": datetime(2026, 12, 15, 0), "catchup": True, "max_active_runs": 1}
-- fill_condition: created_at >= '{{start}}'::timestamp and created_at < '{{end}}'::timestamp
-- dependency: ext:canonical_impressions.view {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:codeless_proj_fulfilled_by_faire_brand_fulfillment_status_log.rebuild {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:codeless_proj_fulfilled_by_faire_fulfillment_brands_live.rebuild {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:codeless_proj_fulfilled_by_faire_retailer_faire_source_access_log.rebuild {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
--
-- Product impressions for FBF/Faire Source brands - Amend (Daily)
-- Includes all CPI fields plus is_faire_source_impression flag (to differentiate between Fbf impressions and Faire Source impressions)
-- Processes impressions from brands after their faire_fulfillment_started_at
-- and before their churn date (if churned)
--
-- Output table: proj_fulfilled_by_faire.fbf_product_impressions

with fbf_brands as (
    -- Brand-level fulfillment and lifecycle dates
    select
        fbl.brand_id
      , fbl.faire_fulfillment_started_at
      , fbl.faire_source_started_at
      , case
            when fbl.fulfilled_by_faire_lifecycle_status = 'churned'
                then fbl.fulfilled_by_faire_status_updated_at
        end as churned_at
    from analytics.proj_fulfilled_by_faire.fulfillment_brands_live fbl
    where fbl.faire_fulfillment_started_at is not null
)

, retailer_access as (
    -- Retailer access windows filtered to those overlapping our date range
    select
        rfsal.retailer_id
      , rfsal.faire_source_access_start_at
      , rfsal.faire_source_access_end_at
    from analytics.proj_fulfilled_by_faire.retailer_faire_source_access_log rfsal
    where rfsal.faire_source_access_start_at < '{{end}}'::timestamp
        and (rfsal.faire_source_access_end_at is null or rfsal.faire_source_access_end_at > '{{start}}'::timestamp)
)

, brand_faire_source_periods as (
    -- Brand Faire Source membership windows filtered to those overlapping our date range
    select
        bfsl.brand_id
      , bfsl.status_start_at
      , bfsl.status_end_at
    from analytics.proj_fulfilled_by_faire.brand_fulfillment_status_log bfsl
    where bfsl.is_on_faire_source
      and bfsl.status_start_at < '{{end}}'::timestamp
      and (bfsl.status_end_at is null or bfsl.status_end_at > '{{start}}'::timestamp)
)

, base_impressions as (
    -- Product impressions for the fill interval, filtered to eligible FbF brands
    select
        pi.id
      , pi.created_at
      , pi.brand_id
      , pi.product_id
      , pi.retailer_id
      , pi.user_id
      , pi.user_session_id
      , pi.visit_id
      , pi.request_id
      , pi.surface
      , pi.platform
      , pi.search_query
      , pi.catnav_path_identifier
      , pi.category_node_uid
      , pi.absolute_position
      , pi.page_position
      , pi.page_number
      , pi.page_size
      , pi.promoted_by
      , pi.badges
      , pi.filters
      , pi.metadata
      , pi.is_viewport_impression
      , pi.max_visible_pct
      , pi.dwell_time_sec
      , pi.has_1hr_action_by_type
      , pi.num_actions_by_type
      , pi.action_id_by_type
      , pi.first_action_at_by_type
      , pi.search_query_variations
      , fbf.faire_source_started_at
    from analytics.canonical.product_impressions pi
    join fbf_brands fbf
        on pi.brand_id = fbf.brand_id
    where pi.created_at >= '{{start}}'::timestamp
        and pi.created_at < '{{end}}'::timestamp
        and pi.created_at >= fbf.faire_fulfillment_started_at
        and (fbf.churned_at is null or pi.created_at < fbf.churned_at)
)

select
    bi.id
  , bi.created_at
  , bi.brand_id
  , bi.product_id
  , bi.retailer_id
  , bi.user_id
  , bi.user_session_id
  , bi.visit_id
  , bi.request_id
  , bi.surface
  , bi.platform
  , bi.search_query
  , bi.catnav_path_identifier
  , bi.category_node_uid
  , bi.absolute_position
  , bi.page_position
  , bi.page_number
  , bi.page_size
  , bi.promoted_by
  , bi.badges
  , bi.filters
  , bi.metadata
  , bi.is_viewport_impression
  , bi.max_visible_pct
  , bi.dwell_time_sec
  , bi.has_1hr_action_by_type
  , bi.num_actions_by_type
  , bi.action_id_by_type
  , bi.first_action_at_by_type
  , bi.search_query_variations
  , bi.faire_source_started_at
  , exists (
        select 1
        from retailer_access ra
        where ra.retailer_id = bi.retailer_id
          and bi.created_at >= ra.faire_source_access_start_at
          and (ra.faire_source_access_end_at is null or bi.created_at < ra.faire_source_access_end_at)
    )
    and exists (
        select 1
        from brand_faire_source_periods bfs
        where bfs.brand_id = bi.brand_id
          and bi.created_at >= bfs.status_start_at
          and (bfs.status_end_at is null or bi.created_at < bfs.status_end_at)
    ) as is_faire_source_impression
from base_impressions bi
