-- owner: somsakul.somboon@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 40 11 * * *
-- dag_args: {"start_date": datetime(2026, 12, 18, 11, 40), "catchup": True, "max_active_runs": 1}
-- alert_slack_channels: #fbf-fs-data-alerts
-- fill_condition: ds = '{{end}}'::date
-- dependency: ext:codeless_proj_fulfilled_by_faire_fbf_sku_brand_inferred_intent.rebuild
-- Runs daily, off midnight UTC to avoid scheduler and warehouse queueing
--
-- Daily snapshot of brand inferred fulfillment intent, one row per SKU per ds.
-- fbf_sku_brand_inferred_intent is a rebuild that keeps only the current state. This amend copies it right after
-- each rebuild so intent can be read point in time, tracked for drift (FAIRE to BRAND) and backtested.
-- Rerunning a day replaces that day's rows.
-- Do not clear and rerun an older day after a later rebuild. fill_condition would rewrite that ds with the
-- current table's rows, not the historical ones (same-day reruns are idempotent).
--
-- DS. '{{end}}' is the scheduled run date, the same run the live table was rebuilt in. as_of_ds is carried
-- from the live table and is the data date the rules used, normally the day before ds.
--
-- COLUMNS. Pinned, no select star, so a change to the live table cannot silently change the snapshot.

select
    '{{end}}'::date as ds
    , as_of_ds
    , product_option_token
    , product_token
    , brand_token
    , brand_name
    , brand_inferred_intent
    , intent_rule
    , brand_go_live_date
    , first_for_sale_ds
    , state
    , consolidated_status
    , is_preorder
    , fulfillment_strategy
    , has_open_wro
    , last_in_warehouse_date
    , days_since_in_warehouse
    , last_brand_shipped_date
    , is_brand_fulfillable
    , l180d_gmv_usd
    , built_at
    , current_timestamp()::timestamp_ntz as snapshot_inserted_at
from proj_fulfilled_by_faire.fbf_sku_brand_inferred_intent
