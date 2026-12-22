-- owner: alexandra.cerf@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 1day
-- id_col: id, ds
-- runs_after: amend
-- dependency: ext:codeless_proj_fulfilled_by_faire_fulfillment_brands_live.rebuild {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:canonical_product_options.snapshot {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:canonical_products.snapshot {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
--
-- Product options snapshots for live fulfillment brands - New Brand Backfill Task
-- Identifies brands added to fulfillment_brands_live during the interval
-- Pulls 407 days of historical snapshots for those new brands (365 days + 6 weeks)
-- so YoY comparisons of the 6-week pre-go-live window are possible.
--
-- Output table: proj_fulfilled_by_faire.fbf_brand_product_options_snapshots

with new_fulfillment_brands as (
  -- Identify brands that were added to fulfillment_brands_live during the interval
  -- Brands are considered "new" if their faire_fulfillment_started_at is within the interval
  select
      brand_id
    , faire_fulfillment_started_at
  from analytics.proj_fulfilled_by_faire.fulfillment_brands_live
  where date(faire_fulfillment_started_at) >= '{{start}}'::date
    and date(faire_fulfillment_started_at) < '{{end}}'::date
)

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
inner join new_fulfillment_brands fbf
  on po.brand_id = fbf.brand_id
inner join analytics.canonical_snapshots.products p
  on po.product_id = p.id
  and po.ds = p.ds
where po.ds >= date(fbf.faire_fulfillment_started_at) - interval '407 days'
  and po.ds < current_date
