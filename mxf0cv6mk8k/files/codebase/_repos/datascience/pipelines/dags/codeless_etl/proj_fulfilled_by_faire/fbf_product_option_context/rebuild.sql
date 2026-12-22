-- owner: somsakul.somboon@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 0 15 * * 0
-- dag_args: {"start_date": datetime(2026, 12, 13, 15), "catchup": False, "max_active_runs": 1}
-- Current-state SKU context for every FbF-relevant product option, one row per option.
-- NOTE the line above must stay free of colons. The Codeless header parser consumes comment lines as
-- long as each one contains a colon and treats them as attributes, so the first colon-free line is what
-- ends the header.
--
-- WHY. The fbf-order-flowchart tool traces a single order and has to answer, per line item, "is this
-- SKU in the warehouse, what is on hand, and what is its strategy". Profiling one lookup on 2026-09-01
-- showed those current-state reads were the slowest part of the whole trace. Two of them dominate,
-- about 11s each, because they scan catalogue-wide tables rather than FbF ones --
-- catalogs.product_option_location_on_hand_inventory_units is roughly 520M rows, and the
-- product_options join to products is similarly unbounded. Materialising them once a day for the FbF
-- slice turns both into a point lookup.
--
-- GRAIN. One row per product_option_token. Validated 2026-09-01 at 136,823 rows and 136,823 distinct
-- tokens. Anything reading this table point-looks-up by token, so the grain must stay 1:1 -- the three
-- ROW_NUMBER dedupes below are what guarantee it.
--
-- POPULATION. Every product option of a brand in fulfillment_brands_live, UNION every option that has
-- ever carried a ShipBob vendor match. The second arm matters because a churned brand's historical
-- orders still get traced, and those options are no longer reachable through the live-brand registry.
--
-- COLUMN NAMES are deliberately the names the consumer already uses rather than tidier ones, so the
-- tool can swap its live per-option queries for a read of this table without remapping.
--
-- FRESHNESS. Rebuilt weekly, Sundays at 15 UTC, matching fbf_replen_mart. Note that the underlying
-- values are not weekly -- ShipBob on-hand re-syncs about every 30 minutes -- so between runs this
-- table can lag the live value by up to a week. Two columns carry that honestly and consumers should
-- surface them rather than presenting a row as current. on_hand_updated_at is when that SKU last
-- synced from ShipBob, and refreshed_at is when this table was built. Anything needing the true
-- current on-hand should read catalogs.product_option_location_on_hand_inventory_units directly,
-- restricted to FbF inventory (see on_hand below).
--
-- NOT HERE. The dated strategy snapshot, which depends on the order's own created_at and so cannot be
-- precomputed per option. It stays a live query and is cheap because the snapshot table is small.
-- Also note product_option_fulfillment_strategy_snapshots is backfilled and is NOT true point-in-time
-- history, so nothing here should be read as "strategy at order time".

WITH scope AS (
    select po.token as product_option_token
    from analytics.production.product_options po
    join analytics.proj_fulfilled_by_faire.fulfillment_brands_live b
        on b.brand_token = po.brand_token
    union
    select distinct m.product_option_token
    from analytics.shipping.fulfillment_product_vendor_matches m
    where m.fulfillment_vendor = 'SHIPBOB'
        and not m.is_deleted
        and m.product_option_token is not null
)

-- a token can carry more than one match row; keep the most recently updated
, vendor as (
    select
        product_option_token
      , token          as vendor_match_token
      , vendor_inventory_id
      , last_synced_at as vendor_last_synced_at
      , row_number() over (
            partition by product_option_token order by updated_at desc
        ) as rn
    from analytics.shipping.fulfillment_product_vendor_matches
    where fulfillment_vendor = 'SHIPBOB'
        and not is_deleted
        and product_option_token is not null
)

-- Until the BRAND-to-FAIRE migration completes, legacy FbF options keep warehouse units in a BRAND location.
, on_hand as (
    select
        oh.product_option_token
      , sum(oh.on_hand_units) as current_on_hand_units
      , max(oh.updated_at)    as on_hand_updated_at
    from analytics.catalogs.product_option_location_on_hand_inventory_units oh
    join analytics.catalogs.inventory_locations il
        on il.token = oh.inventory_location_token
    left join analytics.catalogs.product_option_fulfillment_strategy st
        on st.product_option_token = oh.product_option_token
    where il.managed_by = 'FAIRE'
        or st.fulfillment_strategy = 'FULFILLED_BY_FAIRE'
    group by oh.product_option_token
)

-- latest daily OOS row, bounded to a recent window so this does not scan the full 48M-row history.
-- An option with no row in the window reads as unknown rather than as in stock.
, oos as (
    select
        product_option_token
      , ds            as oos_ds
      , consolidated_status
      , num_available as oos_num_available
      , row_number() over (
            partition by product_option_token order by ds desc
        ) as rn
    from analytics.proj_fulfilled_by_faire.fbf_product_option_oos_daily
    where ds >= dateadd('day', -14, current_date)
)

select
    s.product_option_token

  , st.fulfillment_strategy as current_fulfillment_strategy
  , st.created_at           as current_strategy_created_at
  , st.updated_at           as current_strategy_updated_at

  , v.vendor_match_token
  , v.vendor_inventory_id
  , v.vendor_last_synced_at

  , oh.current_on_hand_units
  , oh.on_hand_updated_at
  , (oh.product_option_token is not null) as on_hand_row_present

  , o.oos_ds
  , o.consolidated_status
  , o.oos_num_available
  , (o.product_option_token is not null) as oos_row_present

  , (pref.product_option_token is not null)       as has_preference_row

  , p.allow_sales_when_out_of_stock
  , po.brand_availability
  , po.orderability_type
  , po.backordered_until_date

  , current_timestamp() as refreshed_at

from scope s
left join analytics.catalogs.product_option_fulfillment_strategy st
    on st.product_option_token = s.product_option_token
left join vendor v
    on v.product_option_token = s.product_option_token
    and v.rn = 1
left join on_hand oh
    on oh.product_option_token = s.product_option_token
left join oos o
    on o.product_option_token = s.product_option_token
    and o.rn = 1
left join analytics.catalogs.product_option_fulfillment_preferences pref
    on pref.product_option_token = s.product_option_token
left join analytics.production.product_options po
    on po.token = s.product_option_token
left join analytics.production.products p
    on p.token = po.product_token
