-- owner: linda.pei@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 0 13 * * 1
-- dag_args: {"start_date": datetime(2026, 11, 23, 13), "catchup": False, "max_active_runs": 1}
-- fill_condition: as_of_week_date = dateadd(day, 1 - dayofweekiso('{{end}}'::date), '{{end}}'::date)
-- dependency: xdep:datascience.codeless_proj_fulfilled_by_faire_fbf_replen_mart.rebuild

-- Weekly ledger of FbF replen recs, one row per SKU per week, so recs can be evaluated later.
-- The mart is a rebuild that keeps only its latest week. This amend copies it into a ledger keyed
-- on as_of_week_date right after each mart rebuild; rerunning a week replaces that week's rows.
-- Do not clear and rerun an older Monday after a later mart rebuild: fill_condition would rewrite
-- that as_of_week with the current mart's SKUs and pins, not the historical run (same-day reruns are
-- idempotent).
-- Design doc https://app.notion.com/p/3eb2efb5c25a813fa7d5f8d783346634
--
-- INPUT. fbf_replen_mart is the only table this reads. The mart works out everything worth saving
-- and this ledger only copies its rows, so the ledger cannot drift from the mart. That includes the
-- OOS day and forecast run the mart used: they come from the mart row, so they always describe the
-- same data as the numbers beside them, even if a new OOS day or forecast run lands after the build.
--
-- RUN DATE. '{{end}}' is the scheduled Monday the mart ran (same 0 13 * * 1 schedule), and
-- as_of_week is the ISO Monday of it. It is the only value the mart does not carry, so it is the
-- only thing worked out here.
--
-- COLUMNS. 36 total, pinned (no select *) so a mart change cannot silently change the ledger.
--   3 the ledger creates (as_of_week_date, id, ledger_inserted_at).
--   33 copied as-is from the mart. Six of them exist in the mart for this ledger's sake:
--     - inbound_on_time_units / inbound_late_units. The open-WRO split of current_inbounding_units
--       by whether the WRO's expected arrival is before the day the mart rebuilt. The ledger takes
--       the mart's clock as it is: a mart rebuilt a day late counts that day's WROs as late.
--     - oos_snapshot_ds, forecast_run_date, forecast_as_of_week. The mart's oos_anchor and fcst_pin.
--     - has_ever_been_in_warehouse. The FbF performance email's F1 test (sku_ever_in_warehouse in
--       dynamo/fbf_performance_email_snapshot/fill.sql). Kept per week because stowed_quantity is
--       overwritten on every ShipBob load.
-- The mart must have these six columns before this compiles. Until a mart rebuild has written them
-- to production, codeless-checks fails on this file.

with run_week as (
    select
        dateadd(day, 1 - dayofweekiso('{{end}}'::date), '{{end}}'::date) as as_of_week
)

select
    r.as_of_week                                                         as as_of_week_date
  , md5(to_varchar(r.as_of_week, 'YYYY-MM-DD') || m.product_option_token) as id
  , current_timestamp()::timestamp_ntz                                     as ledger_inserted_at
  , m.brand_token
  , m.product_option_token
  , m.request_type
  , m.sku_state
  , m.fulfillment_strategy
  , m.oos_status
  , m.current_orderable_inventory
  , m.current_inbounding_units
  , m.inbound_on_time_units
  , m.inbound_late_units
  , m.oos_snapshot_ds
  , m.forecast_run_date
  , m.forecast_as_of_week
  , m.demand_basis
  , m.avg_units_l4w_instock
  , m.weekly_demand_std
  , m.seasonality_index
  , m.gmv_per_unit
  , m.lead_time_weeks
  , m.restock_time_weeks
  , m.horizon_weeks
  , m.safety_stock_units
  , m.num_units_per_case
  , m.lookback_target
  , m.forecast_target
  , m.seasonal_target
  , m.final_target_units
  , m.replen_final_suggestion_cases
  , m.reorder
  , m.week_of_supply
  , m.lost_sale_last_4w
  , m.pot_lost_sale_4w
  , m.has_ever_been_in_warehouse
from proj_fulfilled_by_faire.fbf_replen_mart m
    cross join run_week r
