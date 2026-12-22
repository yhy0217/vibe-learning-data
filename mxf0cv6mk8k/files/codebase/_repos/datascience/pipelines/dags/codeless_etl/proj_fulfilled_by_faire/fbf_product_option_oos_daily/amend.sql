-- owner: alexandra.cerf@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 1day
-- dag_args: {"start_date": datetime(2026, 12, 15, 0), "catchup": True, "max_active_runs": 1}
-- fill_condition: ds >= '{{start}}'::date and ds < '{{end}}'::date
-- dependency: ext:codeless_proj_fulfilled_by_faire_fulfillment_brands_live.rebuild {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:codeless_proj_fulfilled_by_faire_fbf_brand_product_options_snapshots.final {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:canonical_brands.summary {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:canonical_products.summary {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:canonical_product_options.summary {"succeed_on_future": True, "max_default_timeout_seconds": 23 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
--
-- FbF option-grain daily OOS status — daily amend.
-- Recomputes first_for_sale / brand_floor using a rolling 2-year window anchored on
-- the last ds in the fill interval (exclusive {{end}}), then replaces only rows whose
-- ds falls in [{{start}}, {{end}}).
--
-- Output table: proj_fulfilled_by_faire.fbf_product_option_oos_daily
--
-- Logic aligned with personal reference:
-- ai-workspace/personal/carolynmoor/work/fulfillment/20250114_FbF_Dashboards/NS Dash/20260424_fbf_oos_metric.sql

with params as (
    select
        dateadd(year, -2, dateadd(day, -1, '{{end}}'::date))::date as scan_floor
      , dateadd(day, -1, '{{end}}'::date)::date as scan_ceiling
      , true as include_non_population_rows
)

, fbf_brands as (
    select
        b.id as brand_id
      , b.token as brand_token
      , b.name as brand_name
      , fbl.faire_fulfillment_started_at::date as go_live_date
      , case
            when lower(fbl.fulfilled_by_faire_lifecycle_status) = 'churned'
            then coalesce(fbl.fulfilled_by_faire_status_updated_at::date, current_date())
        end as churn_date
    from analytics.proj_fulfilled_by_faire.fulfillment_brands_live fbl
    inner join analytics.canonical.brands b
        on b.token = fbl.brand_token
    where fbl.faire_fulfillment_started_at is not null
)

, product_meta as (
    select
        id as product_id
      , token as product_token
      , greatest(coalesce(min_order_quantity, 1), 1) as min_order_quantity
      , first_purchasable_at
    from analytics.canonical.products
)

, option_meta as (
    select
        id as product_option_id
      , created_at as option_created_at
    from analytics.canonical.product_options
)

, option_day as (
    select
        s.ds::date as ds
      , s.brand_id
      , b.brand_token
      , b.brand_name
      , b.go_live_date
      , s.product_id
      , s.id as product_option_id
      , s.token as product_option_token
      , s.product_lifecycle_state
      , s.state
      , s.num_available
      , s.backordered_until
      , s.is_preorderable
      , s.total_value_usd_lookback:"180d"::float as l180d_gmv
    from analytics.proj_fulfilled_by_faire.fbf_brand_product_options_snapshots s
    inner join fbf_brands b
        on b.brand_id = s.brand_id
    cross join params p
    where s.ds::date between p.scan_floor and p.scan_ceiling
      and s.ds::date < coalesce(b.churn_date, dateadd(day, 1, p.scan_ceiling))
)

, option_first_for_sale as (
    select
        product_option_id
      , min(case
                when product_lifecycle_state = 'PUBLISHED'
                 and state = 'FOR_SALE'
                then ds
            end) as first_for_sale_ds
    from option_day
    group by 1
)

, brand_floor as (
    select
        brand_id
      , min(ds) as floor_ds
    from option_day
    group by 1
)

, flagged as (
    select
        od.ds
      , od.brand_id
      , od.brand_token
      , od.brand_name
      , od.go_live_date
      , od.product_id
      , pm.product_token
      , od.product_option_id
      , od.product_option_token
      , od.product_lifecycle_state
      , od.state
      , od.num_available
      , od.backordered_until
      , od.is_preorderable
      , od.l180d_gmv
      , pm.first_purchasable_at
      , pm.min_order_quantity
      , om.option_created_at
      , ffs.first_for_sale_ds
      , bf.floor_ds as brand_snapshot_floor_ds
      , (od.num_available is not null) as is_inventory_tracked
      , coalesce(od.num_available >= pm.min_order_quantity, false) as is_fulfillable
      , coalesce(
            od.backordered_until is not null
            and od.backordered_until::date > od.ds
          , false
        ) as is_backordered
      , coalesce(
            ffs.first_for_sale_ds is not null
            and ffs.first_for_sale_ds > dateadd(day, 7, bf.floor_ds)
            and ffs.first_for_sale_ds >= om.option_created_at::date
            and od.ds >= ffs.first_for_sale_ds
            and od.ds < dateadd(day, 30, ffs.first_for_sale_ds)
          , false
        ) as is_new
    from option_day od
    left join product_meta pm
        on pm.product_id = od.product_id
    left join option_meta om
        on om.product_option_id = od.product_option_id
    left join option_first_for_sale ffs
        on ffs.product_option_id = od.product_option_id
    left join brand_floor bf
        on bf.brand_id = od.brand_id
)

, classified as (
    select
        f.*
      , (coalesce(f.l180d_gmv, 0) > 0 or f.is_new) as is_active
      , coalesce(
            f.product_lifecycle_state = 'PUBLISHED'
            and f.state in ('FOR_SALE', 'SALES_PAUSED')
            and (coalesce(f.l180d_gmv, 0) > 0 or f.is_new)
          , false
        ) as is_in_population
    from flagged f
)

, final as (
    select
        c.*
      , (c.is_in_population and c.is_fulfillable) as is_in_stock
      , c.ds >= c.go_live_date as is_live_fulfillment
      , case
            when not c.is_in_population then 'inactive'
            when c.is_fulfillable then 'in_stock'
            when c.is_backordered then 'OOS - not purchasable'
            when c.state = 'SALES_PAUSED' then 'OOS - not purchasable'
            when c.is_preorderable then 'OOS - preorder'
            when not c.is_inventory_tracked then 'untracked'
            when c.state = 'FOR_SALE' then 'OOS - ATS'
            else 'OOS - not purchasable'
        end as consolidated_status
    from classified c
    cross join params p
    where c.is_in_population or p.include_non_population_rows
)

select
    ds
  , brand_id
  , brand_token
  , brand_name
  , product_id
  , product_token
  , product_option_id
  , product_option_token
  , product_lifecycle_state
  , state
  , l180d_gmv
  , first_purchasable_at
  , option_created_at
  , first_for_sale_ds
  , brand_snapshot_floor_ds
  , min_order_quantity
  , num_available
  , backordered_until
  , is_preorderable
  , is_new
  , is_active
  , is_in_population
  , is_inventory_tracked
  , is_fulfillable
  , is_in_stock
  , is_live_fulfillment
  , consolidated_status
  , 0.13::float as target_oos_rate
from final
where ds >= '{{start}}'::date
  and ds < '{{end}}'::date
