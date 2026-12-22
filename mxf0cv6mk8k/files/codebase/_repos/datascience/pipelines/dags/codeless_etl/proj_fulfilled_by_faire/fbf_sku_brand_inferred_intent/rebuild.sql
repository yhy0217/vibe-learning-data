-- owner: somsakul.somboon@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 40 11 * * *
-- dag_args: {"start_date": datetime(2026, 12, 18, 11, 40), "catchup": False, "max_active_runs": 1}
-- alert_slack_channels: #fbf-fs-data-alerts
-- Runs daily, off midnight UTC to avoid scheduler and warehouse queueing
--
-- Brand inferred fulfillment intent, one row per live SKU of a live FbF brand. Rebuild mode, current state.
-- The daily history lives in fbf_sku_brand_inferred_intent_snapshots, which copies this table after each build.
-- Scoping doc https://app.notion.com/p/4052efb5c25a8158b94bdd212db94559
-- Usage guide https://app.notion.com/p/4062efb5c25a81e197b4cd1d6c492a93
-- Methodology https://app.notion.com/p/4062efb5c25a81edb11dd436754f23fb
--
-- WHAT IT ANSWERS. How the brand is choosing to fulfill each SKU, FAIRE or BRAND, inferred from what the
-- brand does, not from anything the brand declared. productOptionFulfillmentStrategy records state (on hand
-- above zero or not), so a SKU that ran out last week reads FULFILLED_BY_BRAND there but stays FAIRE here.
--
-- POPULATION. Option state in ('FOR_SALE','SALES_PAUSED') and product lifecycle PUBLISHED, the same live
-- predicate as the catalog culling metric, at brands that have gone live and not churned.
--
-- AS OF. Every window is measured from as_of_ds, the latest ds in fbf_product_option_oos_daily, not
-- current_date. That keeps a late upstream from shifting the windows, and it is the date the stock
-- columns describe.
--
-- RULES, checked in order. intent_rule records which one fired.
--   NEW_BRAND          brand went live under 30 days ago -> NEW_BRAND. It has not had time to send a first inbound.
--   NEW_SKU            SKU first for sale under 30 days ago -> NEW_SKU.
--   ON_HAND_OR_INBOUND on hand in ShipBob now, or a WRO opened in the last 60 days that has not completed -> FAIRE.
--                      A WRO open longer than 60 days is ignored, a WRO that never arrives is not a signal.
--   IN_WAREHOUSE_GRACE in the warehouse within the brand's grace window -> FAIRE. Treated as a restock gap.
--   NEVER_SENT         never in the warehouse -> BRAND, regardless of sales or stock.
--   BRAND_SHIPPED_L7D  out past the grace window and the brand shipped an order of it in the last 7 days -> BRAND.
--   BRAND_HAS_STOCK    out past the grace window and the brand holds sendable stock (num_available >= MOQ) -> BRAND.
--   DEFAULT            out past the grace window with no brand signal -> FAIRE.
--
-- GRACE WINDOW. The brand's own P95 restock time, so a slow-restocking brand is not read as keeping a SKU.
-- A restock is a stockout at FbF (on hand to zero in the strategy snapshot) that came back on hand, restocked in
-- the 180 days to as_of_ds. Brands with 10+ restocks use their own P95, floored at 30 days so a brand whose
-- restocks were all quick flickers still gets a month. Brands with fewer use the P95 across all live brands
-- (60 days if no restocks at all). Only completed restocks count: an open stockout is not evidence of how long
-- the brand takes to restock, and counting it would let SKUs the brand stopped sending stretch its own window.
-- Replaces the flat 45 days (about P88 program-wide; P95 was 60) used through 2026-11.
--
-- LAST IN WAREHOUSE. The latest of three dates, the same warehouse-presence test as the FbB Drivers report
-- (Mode 87efb7dc225b) plus the strategy snapshot. Each one alone misses cases.
--   a day the strategy snapshot shows FULFILLED_BY_FAIRE (ShipBob on hand above zero; history from 2026-06-11)
--   the creation date of a shipped FbF order that was never flipped
--   the completion date of a WRO that stowed units
--
-- BRAND-SIDE STOCK. is_fulfillable, not is_in_stock. is_in_stock is also false for every SKU outside the OOS
-- metric population (no L180D GMV), so it would hide brand stock on slow sellers. num_available is the brand's
-- own count once the SKU is not on hand at FbF. Untracked inventory (num_available null) never passes.

with as_of as (
    select max(ds) as as_of_ds
    from analytics.proj_fulfilled_by_faire.fbf_product_option_oos_daily
)

, live_brands as (
    -- Roster and go-live from the status log, the source of truth (fulfillment_brands_live is deprecated).
    -- A brand can have several is_on_fbf periods (tier switches), so aggregate. Go-live is its first FbF period.
    select
        brand_token
        , min(status_start_at)::date as go_live_date
    from analytics.proj_fulfilled_by_faire.brand_fulfillment_status_log
    where is_on_fbf
    group by 1
    having max(iff(has_current_status, 1, 0)) = 1
)

, pool as (
    select
        a.as_of_ds
        , o.brand_token
        , o.brand_name
        , o.product_token
        , o.product_option_token
        , b.go_live_date
        , coalesce(o.first_for_sale_ds, o.option_created_at::date) as first_for_sale_ds
        , o.state
        , o.consolidated_status
        , o.l180d_gmv
        , o.is_preorderable
        , o.is_fulfillable
        , s.fulfillment_strategy
    from analytics.proj_fulfilled_by_faire.fbf_product_option_oos_daily as o
    join as_of as a
        on o.ds = a.as_of_ds
    join live_brands as b
        on o.brand_token = b.brand_token
    left join analytics.catalogs.product_option_fulfillment_strategy as s
        on o.product_option_token = s.product_option_token
    where o.state in ('FOR_SALE', 'SALES_PAUSED')
        and o.product_lifecycle_state = 'PUBLISHED'
        and b.go_live_date <= a.as_of_ds
)

, flipped_orders as (
    select distinct brand_order_token
    from analytics.production.brand_order_fulfilled_by_changes
)

, order_dates as (
    -- last genuine FbF order and last brand-shipped order per SKU. Shipped, not cancelled.
    select
        oi.product_option_token
        , max(iff(pbo.fulfilled_by = 'FAIRE' and f.brand_order_token is null, o.created_at::date, null)) as last_fbf_order_date
        , max(iff(pbo.fulfilled_by = 'BRAND', bo.shipped_at::date, null)) as last_brand_shipped_date
    from analytics.canonical.brand_orders as bo
    join analytics.canonical.orders as o
        on bo.order_id = o.id
    join analytics.production.brand_orders as pbo
        on bo.id = pbo.id
    join analytics.production.order_items as oi
        on bo.id = oi.brand_order_id
    join pool as p
        on oi.product_option_token = p.product_option_token
    left join flipped_orders as f
        on bo.token = f.brand_order_token
    where bo.state not in ('CANCELED', 'FAILED')
        and bo.shipped_at is not null
        and o.created_at >= '2024-01-01'
    group by 1
)

, fbf_snapshot_days as (
    -- single scan of the strategy snapshot: every day a SKU was on hand at FbF (on hand above zero)
    select
        product_option_token
        , ds
    from analytics.proj_fulfilled_by_faire.product_option_fulfillment_strategy_snapshots
    where fulfillment_strategy = 'FULFILLED_BY_FAIRE'
)

, strategy_history as (
    select
        s.product_option_token
        , max(s.ds) as last_on_hand_date
    from fbf_snapshot_days as s
    join pool as p
        on s.product_option_token = p.product_option_token
    group by 1
)

, on_hand_days as (
    -- on-hand days of live-brand SKUs in the 365 days to as_of_ds. Restocks are kept for the last 180 days,
    -- so a year back covers any stockout up to ~185 days long without clipping its start.
    select
        s.product_option_token
        , po.brand_token
        , s.ds
    from fbf_snapshot_days as s
    join as_of as a
        on s.ds <= a.as_of_ds
        and s.ds > dateadd(day, -365, a.as_of_ds)
    join analytics.production.product_options as po
        on s.product_option_token = po.token
    join live_brands as b
        on po.brand_token = b.brand_token
)

, snapshot_calendar as (
    select distinct ds
    from on_hand_days
)

, sku_days as (
    -- one row per SKU per snapshot day from its first on-hand day, 1 when on hand
    select
        k.product_option_token
        , k.brand_token
        , c.ds
        , iff(d.ds is not null, 1, 0) as is_on_hand
    from (
        select product_option_token, brand_token, min(ds) as first_on_hand_ds
        from on_hand_days
        group by 1, 2
    ) as k
    join snapshot_calendar as c
        on c.ds >= k.first_on_hand_ds
    left join on_hand_days as d
        on k.product_option_token = d.product_option_token
        and c.ds = d.ds
)

, sku_runs as (
    -- consecutive days with the same on-hand flag share a run id
    select
        *
        , sum(iff(is_on_hand <> prev_on_hand, 1, 0)) over (partition by product_option_token order by ds) as run_id
    from (
        select
            *
            , lag(is_on_hand, 1, is_on_hand) over (partition by product_option_token order by ds) as prev_on_hand
        from sku_days
    )
)

, restocks as (
    -- a stockout run followed by an on-hand run is one completed restock
    select
        brand_token
        , days_out
        , restocked_ds
    from (
        select
            product_option_token
            , brand_token
            , min(is_on_hand) as is_on_hand
            , count(*) as days_out
            , lead(min(ds)) over (partition by product_option_token order by min(ds)) as restocked_ds
        from sku_runs
        group by product_option_token, brand_token, run_id
    )
    where is_on_hand = 0
        and restocked_ds is not null
)

, recent_restocks as (
    select r.*
    from restocks as r
    join as_of as a
        on r.restocked_ds > dateadd(day, -180, a.as_of_ds)
)

, program_grace as (
    select percentile_cont(0.95) within group (order by days_out) as program_p95_days
    from recent_restocks
)

, brand_grace as (
    select
        b.brand_token
        , coalesce(r.restocks, 0) as brand_restocks_l180d
        , r.brand_p95_days
        , iff(coalesce(r.restocks, 0) >= 10, 'BRAND_P95', 'PROGRAM_P95') as grace_basis
        , ceil(iff(
            coalesce(r.restocks, 0) >= 10
            , greatest(r.brand_p95_days, 30)
            , greatest(coalesce(g.program_p95_days, 60), 30)
        )) as grace_days
    from live_brands as b
    cross join program_grace as g
    left join (
        select
            brand_token
            , count(*) as restocks
            , percentile_cont(0.95) within group (order by days_out) as brand_p95_days
        from recent_restocks
        group by 1
    ) as r
        on b.brand_token = r.brand_token
)

-- WRO completion time, the first Completed event in the status history. The same value the legacy
-- proj_fulfilled_by_faire.shipbob_wros carried as completed_at (deprecated 2026-11-20).
, wro_completed as (
    select
        user_id
        , wro_id
        , min(status_at) as completed_at
    from analytics.raw_shipbob.shipbob_warehouse_receiving_order_status_history
    where status = 'Completed'
    group by 1, 2
)

-- One row per WRO line (order x inventory item), the grain of the legacy shipbob_wros.
, wro_lines as (
    select
        i.sku
        , i.expected_quantity
        , i.stowed_quantity
        , o.status
        , o.insert_date
        , o.last_updated_date
        , c.completed_at
    from analytics.raw_shipbob.shipbob_warehouse_receiving_order_items as i
    join analytics.raw_shipbob.shipbob_warehouse_receiving_orders as o
        on i.user_id = o.user_id
        and i.wro_id = o.wro_id
    left join wro_completed as c
        on i.user_id = c.user_id
        and i.wro_id = c.wro_id
)

, wros as (
    select
        w.sku as product_option_token
        , max(iff(w.stowed_quantity > 0, to_date(coalesce(w.completed_at, w.last_updated_date)), null)) as last_stow_date
        , max(iff(
            w.status not in ('Completed', 'Cancelled')
            and w.expected_quantity > 0
            and w.insert_date::date > dateadd(day, -60, p.as_of_ds)
            , 1, 0
        )) = 1 as has_open_wro
    from wro_lines as w
    join pool as p
        on w.sku = p.product_option_token
    group by 1
)

, signals as (
    select
        p.*
        , coalesce(w.has_open_wro, false) as has_open_wro
        , greatest_ignore_nulls(sh.last_on_hand_date, od.last_fbf_order_date, w.last_stow_date) as last_in_warehouse_date
        , od.last_brand_shipped_date
        , g.grace_days
        , g.grace_basis
        , g.brand_restocks_l180d
    from pool as p
    left join order_dates as od
        on p.product_option_token = od.product_option_token
    left join strategy_history as sh
        on p.product_option_token = sh.product_option_token
    left join wros as w
        on p.product_option_token = w.product_option_token
    left join brand_grace as g
        on p.brand_token = g.brand_token
)

, ruled as (
    select
        *
        , case
            when datediff(day, go_live_date, as_of_ds) < 30 then 'NEW_BRAND'
            when datediff(day, first_for_sale_ds, as_of_ds) < 30 then 'NEW_SKU'
            when fulfillment_strategy = 'FULFILLED_BY_FAIRE' or has_open_wro then 'ON_HAND_OR_INBOUND'
            when datediff(day, last_in_warehouse_date, as_of_ds) <= grace_days then 'IN_WAREHOUSE_GRACE'
            when last_in_warehouse_date is null then 'NEVER_SENT'
            when last_brand_shipped_date > dateadd(day, -7, as_of_ds) then 'BRAND_SHIPPED_L7D'
            when is_fulfillable and coalesce(fulfillment_strategy, '') <> 'FULFILLED_BY_FAIRE' then 'BRAND_HAS_STOCK'
            else 'DEFAULT'
        end as intent_rule
    from signals
)

select
    as_of_ds
    , product_option_token
    , product_token
    , brand_token
    , brand_name
    , case
        when intent_rule in ('NEW_BRAND', 'NEW_SKU') then intent_rule
        when intent_rule in ('NEVER_SENT', 'BRAND_SHIPPED_L7D', 'BRAND_HAS_STOCK') then 'BRAND'
        else 'FAIRE'
    end as brand_inferred_intent
    , intent_rule
    , go_live_date as brand_go_live_date
    , first_for_sale_ds
    , state
    , consolidated_status
    , is_preorderable as is_preorder
    , fulfillment_strategy
    , has_open_wro
    , last_in_warehouse_date
    , datediff(day, last_in_warehouse_date, as_of_ds) as days_since_in_warehouse
    , last_brand_shipped_date
    , coalesce(is_fulfillable, false) as is_brand_fulfillable
    , l180d_gmv as l180d_gmv_usd
    , grace_days
    , grace_basis
    , brand_restocks_l180d
    , current_timestamp()::timestamp_ntz as built_at
from ruled
