-- owner: somsakul.somboon@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 0 15 * * 0
-- dag_args: {"start_date": datetime(2026, 12, 13, 15), "catchup": False, "max_active_runs": 1}
-- Monthly LOCKED FbF Volume Forecast snapshots (brand x day/week cases plan).
-- One row per forecast_version (lock date) x brand x flow x forecast_date:
--   OUTBOUND:           daily M-F cases from the locked workbook's "Daily Cases by
--                       Brand" (zeros kept pre-activation so window sums need no
--                       calendar join).
--   INBOUND_REPLEN:     weekly Monday-dated cases, Replen Projection V:AI
--                       (adherence-scaled).
--   INBOUND_ACTIVATION: known landings at receive week (source ACTIVATION) plus the
--                       program-level unknown-brand allowance (source ACTIVATION_FLOOR,
--                       brand_token NULL - the Summary r34 residual incl. overlay).
--   INBOUND_MOVE:       Elwood -> MDW-12 move cases at receive week.
-- Staging is appended per lock by the local loader (load_locked_snapshot.py in the
-- fbf-daily-pacing-slack skill), which parses the locked Google Sheets workbook;
-- this rebuild re-materializes all versions.
-- OUTBOUND source tag mirrors how the locked plan was actually BUILT (verified
-- against the 2026-07-15 lock's generator). Live-at-lock uses the ACTUAL go-live
-- (fulfillment_brands_live.faire_fulfillment_started_at, stable once set) - NOT the
-- sheet's resolved planned go-live, which includes planned dates that passed
-- without the brand actually activating:
--   DEMAND_FORECAST = brand live at lock (started_at <= forecast_version):
--                     Vas xgboost, de-censored, FSM-bumped on market week.
--   FALLBACK        = brand NOT live at lock: 0.70 x trailing Faire run-rate
--                     (max of L8W/L12W/L180D weekly GMV), flat, gated at go-live.
--                     No model involvement.
--   SWAG            = placeholder brands with no Faire history (Mattel), stamped
--                     by the loader.
-- LEGACY vintages (pre-model monthly plans, backfilled program-level with
-- brand_token NULL by backfill_legacy_volume_forecast.py): LEGACY_PLAN (outbound
-- picks, weekly Monday-dated - NOT daily), LEGACY_EXISTING -> INBOUND_REPLEN and
-- LEGACY_ACTIVATION -> INBOUND_ACTIVATION (raw units, not cases). Never
-- DEMAND_FORECAST - none of those vintages used the model.
-- Validated vs workbook Summary: replen r44 / activation r34 / move r48 tie out
-- exactly; outbound ~= r16 within 0.3% (gating methodology differs slightly).
SELECT
    s.forecast_version,
    s.loaded_at                                        AS snapshot_at,
    s.source_spreadsheet_id,
    s.brand_name,
    s.brand_token,
    CASE s.source                                      -- OUTBOUND is daily (weekly for LEGACY vintages); INBOUND_* are weekly, Monday-dated
        WHEN 'REPLEN'            THEN 'INBOUND_REPLEN'
        WHEN 'LEGACY_EXISTING'   THEN 'INBOUND_REPLEN'
        WHEN 'ACTIVATION'        THEN 'INBOUND_ACTIVATION'
        WHEN 'ACTIVATION_FLOOR'  THEN 'INBOUND_ACTIVATION'
        WHEN 'LEGACY_ACTIVATION' THEN 'INBOUND_ACTIVATION'
        WHEN 'MOVE'              THEN 'INBOUND_MOVE'
        ELSE 'OUTBOUND'
    END                                                AS flow,
    s.forecast_date,
    s.forecast_cases,                                  -- picks = units = cases in the volume model
    COALESCE(s.source,
             IFF(COALESCE(l.started <= s.forecast_version, FALSE),
                 'DEMAND_FORECAST', 'FALLBACK'))       AS source,
    s.activation_date,                                 -- resolved go-live (sheet: Kari GoLive -> Activation Known -> Data-Orders)
    COALESCE(l.started <= s.forecast_version, FALSE)   AS is_live_at_lock,
    s.is_mdw12
FROM analytics._temp.fbf_volume_forecast_locked_staging s
LEFT JOIN (
    SELECT brand_token, faire_fulfillment_started_at::DATE AS started
    FROM analytics.proj_fulfilled_by_faire.fulfillment_brands_live
) l ON l.brand_token = s.brand_token
