-- owner: alexandra.cerf@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 1day
-- dag_args: {"start_date": datetime(2026, 12, 10, 0), "catchup": True, "max_active_runs": 1}
-- fill_condition: ds >= '{{start}}'::date and ds < '{{end}}'::date
-- dependency: ext:codeless_proj_fulfilled_by_faire_fulfillment_brands_live.rebuild {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:canonical_product_options.snapshot {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:canonical_products.snapshot {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
--
-- Product options snapshots for live fulfillment brands - Daily Amend Task
-- Processes one day at a time (yesterday's snapshot data)
-- Fast, efficient daily processing for all current fulfillment brands
--
-- Output table: proj_fulfilled_by_faire.fbf_brand_product_options_snapshots

select
    po.ds
  , po.id
  , po.token
  , po.brand_id
  , po.product_id
  , po.is_in_stock
  , po.state
  , po.is_preorderable
  , po.num_available
  , po.num_units_preordered
  , po.total_value_usd_lookback
  , po.created_at
  , po.name
  , po.wholesale_price_usd
  , fbf.faire_fulfillment_started_at as fbf_started_at
  , p.lifecycle_state as product_lifecycle_state
from analytics.canonical_snapshots.product_options po
inner join analytics.proj_fulfilled_by_faire.fulfillment_brands_live fbf
  on po.brand_id = fbf.brand_id
inner join analytics.canonical_snapshots.products p
  on po.product_id = p.id
  and po.ds = p.ds
where po.ds >= '{{start}}'::date
  and po.ds < '{{end}}'::date
