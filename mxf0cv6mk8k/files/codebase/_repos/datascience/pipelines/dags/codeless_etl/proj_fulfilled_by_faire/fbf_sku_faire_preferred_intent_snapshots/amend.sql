-- owner: somsakul.somboon@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 40 11 * * *
-- dag_args: {"start_date": datetime(2026, 12, 18, 11, 40), "catchup": True, "max_active_runs": 1}
-- alert_slack_channels: #fbf-fs-data-alerts
-- fill_condition: ds = '{{end}}'::date
-- dependency: ext:codeless_proj_fulfilled_by_faire_fbf_sku_faire_preferred_intent.rebuild
-- Runs daily, off midnight UTC to avoid scheduler and warehouse queueing
--
-- Daily snapshot of Faire preferred intent, one row per live SKU per ds, every brand.
-- fbf_sku_faire_preferred_intent is a rebuild that keeps only the current state. This amend copies it right after
-- each rebuild so the want list can be read point in time and compared with brand inferred intent history.
-- Rerunning a day replaces that day's rows.
-- Do not clear and rerun an older day after a later rebuild. fill_condition would rewrite that ds with the
-- current table's rows, not the historical ones (same-day reruns are idempotent).
--
-- SIZE. About 185M rows a day. Chosen over a sales-only scope on 2026-10-27 (about 3.5 GB a day of storage).
--
-- COLUMNS. Pinned, no select star, so a change to the live table cannot silently change the snapshot.

select
    '{{end}}'::date as ds
    , as_of_ds
    , product_option_token
    , product_token
    , brand_token
    , brand_name
    , faire_preferred_intent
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
    , built_at
    , current_timestamp()::timestamp_ntz as snapshot_inserted_at
from proj_fulfilled_by_faire.fbf_sku_faire_preferred_intent
