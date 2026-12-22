-- owner: somsakul.somboon@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 0 15 * * 1
-- dag_args: {"start_date": datetime(2026, 12, 14, 0), "catchup": False, "max_active_runs": 1}
-- alert_slack_channels: #fbf-fs-data-alerts
-- fill_condition: forecast_version in (select distinct forecast_version from analytics.proj_fulfilled_by_faire.fbf_vf_brand_week_inputs)
-- dependency: ext:codeless_proj_fulfilled_by_faire_fbf_vf_brand_week_inputs.final {"succeed_on_future": True, "max_default_timeout_seconds": 8 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- Runs weekly on Mondays after fbf_vf_brand_week_inputs rebuilds
--
-- Weekly vintages of the FbF Volume Forecast (non-labor) brand x week inputs.
-- fbf_vf_brand_week_inputs is a rebuild that keeps only its latest forecast_version, so the
-- inputs behind a monthly lock cannot be traced back once the next run overwrites them. This
-- amend copies the whole table into a ledger keyed on forecast_version right after each rebuild.
-- Rerunning the same forecast_version replaces that version's rows (fill_condition deletes the
-- versions currently in the source, then the query re-inserts them); older versions are kept.
--
-- COLUMNS. Every source column as-is, plus
--   snapshot_id           forecast_version || '-' || source id (source id is unique within a version only)
--   snapshot_inserted_at  when this copy was written

select
    to_char(i.forecast_version, 'YYYY-MM-DD') || '-' || i.id as snapshot_id
  , current_timestamp()::timestamp_ntz                     as snapshot_inserted_at
  , i.*
from analytics.proj_fulfilled_by_faire.fbf_vf_brand_week_inputs i
