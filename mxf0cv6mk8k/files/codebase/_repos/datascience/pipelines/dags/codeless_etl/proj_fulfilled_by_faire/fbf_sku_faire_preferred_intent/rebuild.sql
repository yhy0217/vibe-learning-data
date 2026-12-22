-- owner: somsakul.somboon@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 40 11 * * *
-- dag_args: {"start_date": datetime(2026, 12, 18, 11, 40), "catchup": False, "max_active_runs": 1}
-- alert_slack_channels: #fbf-fs-data-alerts
-- Runs daily, off midnight UTC to avoid scheduler and warehouse queueing
--
-- Faire preferred fulfillment intent, one row per live SKU of every Faire brand. Rebuild mode, current state.
-- The daily history lives in fbf_sku_faire_preferred_intent_snapshots, which copies this table after each build.
-- Read it next to fbf_sku_brand_inferred_intent (same product_option_token). Faire preferred FAIRE with brand
-- inferred BRAND is the push list.
-- Scoping doc https://app.notion.com/p/4052efb5c25a8158b94bdd212db94559
-- Usage guide https://app.notion.com/p/4062efb5c25a81e1a5cec27ce99f71eb
-- Methodology https://app.notion.com/p/4062efb5c25a81368b6afda27f55275c
--
-- WHAT IT ANSWERS. How Faire wants each SKU fulfilled, FAIRE or BRAND, regardless of what the brand does today
-- or how the SKU is fulfilled. It is our want list, based on velocity and what the warehouse can physically hold.
--
-- POPULATION. Every product option in ('FOR_SALE','SALES_PAUSED') on a PUBLISHED product, every brand, not only
-- FbF brands, so the same list sizes prospects and onboarding. About 185M rows. Most have no sales and land BRAND.
--
-- RULES, checked in order. preferred_rule records which one fired.
--   NEW_SKU             first published under 30 days ago -> NEW_SKU. Too new to rank.
--   EXCLUDED_CUSTOM     custom or customised at order -> BRAND. Cannot be stocked.
--   EXCLUDED_BULKY      over 50 lb, or over 48 in on any side -> BRAND.
--   EXCLUDED_PERISHABLE one of 17 temperature-controlled or short-shelf-life categories -> BRAND.
--   TOP_80_PCT_GMV      inside the SKUs that make up the brand's top 80% of L180D GMV -> FAIRE.
--   BOTTOM_20_PCT_GMV   everything else, including every SKU with no L180D sales -> BRAND.
-- Exclusions follow the Never Sent SKUs scoping doc (Notion 3bb2efb5c25a806390dcd9b28762d077), except bulky reads
-- the normalised cm / kg columns on canonical.product_options, so no unit mix-ups.
--
-- VELOCITY. Rank the brand's live SKUs by L180D GMV, highest first, but shove excluded SKUs (custom, bulky,
-- perishable) to the very bottom. Take the running share of the brand's TOTAL GMV before each SKU. A stockable SKU
-- is in the top 80% when that prior share is under 0.80, so the SKU that crosses 80% is in. Excluded GMV therefore
-- counts toward the 20% non-FAIRE share: a brand with 5% excluded gets FAIRE up to 80% of its total GMV, and a
-- brand with more than 20% excluded gets every stockable SKU as FAIRE.

with taxonomy as (
    select
        id as taxonomy_type_id
        , group_name
    from analytics.production.taxonomy_types
)

, customised_at_order as (
    -- options a retailer has ever customised at checkout
    select distinct oi.product_option_token
    from analytics.production.item_customizations as ic
    join analytics.production.order_items as oi
        on ic.order_item_id = oi.id
)

, pool as (
    select
        po.token as product_option_token
        , pr.token as product_token
        , b.token as brand_token
        , b.name as brand_name
        , po.state
        , coalesce(po.is_preorderable, false) as is_preorder
        , greatest_ignore_nulls(pr.first_published_at, po.created_at)::date as first_published_ds
        , coalesce(po.total_value_usd_lookback:"180d"::float, 0) as l180d_gmv_usd
        , po.weight_kg
        , po.length_cm
        , po.width_cm
        , po.height_cm
        , t.group_name as taxonomy_group_name
        , (coalesce(pr.is_custom, false) or ppr.merchandising_type = 'CUSTOM' or coalesce(ppr.custom, false)
            or c.product_option_token is not null) as is_custom
    from analytics.canonical.product_options as po
    join analytics.canonical.products as pr
        on po.product_id = pr.id
    join analytics.canonical.brands as b
        on po.brand_id = b.id
    left join analytics.production.products as ppr
        on pr.token = ppr.token
    left join taxonomy as t
        on pr.taxonomy_type_id = t.taxonomy_type_id
    left join customised_at_order as c
        on po.token = c.product_option_token
    where po.state in ('FOR_SALE', 'SALES_PAUSED')
        and pr.lifecycle_state = 'PUBLISHED'
)

, flagged as (
    select
        *
        , coalesce(
            weight_kg * 2.20462 > 50
            or greatest_ignore_nulls(length_cm, width_cm, height_cm) * 0.393701 > 48
            , false
        ) as is_bulky
        , coalesce(taxonomy_group_name in (
            'Hot Chocolate Mix', 'Cake', 'Cookie', 'Cheese', 'Chocolate', 'Butter', 'Broth', 'Pesto', 'Ham'
            , 'Salami', 'Soup', 'Beef', 'Sausage', 'Chocolate Box', 'Herbs', 'Breads & Flatbreads'
            , 'Chocolate Covered Sweets'
        ), false) as is_perishable
    from pool
)

, excluded as (
    select
        *
        , is_custom or is_bulky or is_perishable as is_excluded
    from flagged
)

, ranked as (
    -- excluded SKUs sort last, so their GMV fills the 20% non-FAIRE share; the share is of total brand GMV
    select
        *
        , coalesce(
            sum(l180d_gmv_usd) over (
                partition by brand_token
                order by is_excluded, l180d_gmv_usd desc, product_option_token
                rows between unbounded preceding and 1 preceding
            ) / nullif(sum(l180d_gmv_usd) over (partition by brand_token), 0)
            , 0
        ) as prior_cum_gmv_share
    from excluded
)

, ruled as (
    select
        *
        , case
            when datediff(day, first_published_ds, current_date()) < 30 then 'NEW_SKU'
            when is_custom then 'EXCLUDED_CUSTOM'
            when is_bulky then 'EXCLUDED_BULKY'
            when is_perishable then 'EXCLUDED_PERISHABLE'
            when l180d_gmv_usd > 0 and prior_cum_gmv_share < 0.80 then 'TOP_80_PCT_GMV'
            else 'BOTTOM_20_PCT_GMV'
        end as preferred_rule
    from ranked
)

select
    current_date() as as_of_ds
    , product_option_token
    , product_token
    , brand_token
    , brand_name
    , case
        when preferred_rule = 'NEW_SKU' then 'NEW_SKU'
        when preferred_rule = 'TOP_80_PCT_GMV' then 'FAIRE'
        else 'BRAND'
    end as faire_preferred_intent
    , preferred_rule
    , state
    , is_preorder
    , first_published_ds
    , l180d_gmv_usd
    , prior_cum_gmv_share
    , is_custom
    , is_bulky
    , is_perishable
    , taxonomy_group_name
    , current_timestamp()::timestamp_ntz as built_at
from ruled
