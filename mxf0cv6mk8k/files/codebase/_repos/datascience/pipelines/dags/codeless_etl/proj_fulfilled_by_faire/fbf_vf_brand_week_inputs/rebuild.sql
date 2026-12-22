-- owner: somsakul.somboon@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 0 15 * * 1
-- dag_args: {"start_date": datetime(2026, 11, 9, 0), "catchup": False, "max_active_runs": 1}
-- alert_slack_channels: #fbf-fs-data-alerts
-- dependency: xdep:datascience.codeless_proj_fulfilled_by_faire_fbf_replen_mart.rebuild
-- Runs weekly on Mondays after fbf_replen_mart (Airflow 2) rebuilds
--
-- FbF Volume Forecast (non-labor) - brand x week inputs.
-- One row per brand x forecast week for the next horizon_weeks Mondays, as of CURRENT_DATE().
-- Replaces the workbook's Data-Forecast, Data - Replenishment Target, Brand Adherence,
-- Activation (Known) and Drivers tabs. The engine (fbf_vf_forecast.sql) reads this table.
--
-- FORECAST RELEASE PINNING & FALLBACKS:
--   primary (CUR)  pinned to fbf_replen_mart's accepted (forecast_run_date, forecast_as_of_week,
--                  forecast_model_family) so brand demand, SKU demand shares (fbf_vf_sku_week_inputs),
--                  and non-mart fallback SKU targets (fw) use the exact same forecast release and
--                  model family ('v2' vs 'v3') as fbf_replen_mart. This prevents independently jumping
--                  ahead to a newer partial Monday publish AND refuses same-date V2/V3 mismatches
--                  while preserving legitimate mixed V3 artifact names per option under #80770.
--                  If forecast_as_of_week is NULL on mart rows, forecast_run_date is accepted only
--                  when that run_date has a single unique as_of_week vintage within that model family;
--                  if the mart has no accepted forecast_run_date or valid forecast_model_family, CUR
--                  stays empty (falling back to flat/lookback).
--   prior (OLD)    the latest forecast release strictly earlier than CUR in both run_date and
--                  as_of_week within the SAME model family (skipping same-vintage replays and never
--                  switching between v2 and v3). Prior-run fallback is allowed ONLY for brand x week
--                  demand (bw: CUR -> OLD -> mart flat lookback -> 0); non-mart SKU targets (fw) and
--                  SKU demand shares (sku_fc) stay on CUR only.
--   dedup/replay   rows within each pinned release are deduplicated at (option, target week) by latest
--                  prediction_timestamp with deterministic tiebreakers so replays never double-count.
--   deploy order   requires #81687 deployed and a successful fbf_replen_mart rebuild (materializing
--                  forecast_model_family on analytics.proj_fulfilled_by_faire.fbf_replen_mart) before
--                  enabling #81685.
--
-- INBOUND per brand x week = booked WROs + overdue WROs + forecast shipments (backtested 11/10/26,
-- ~/faire/inbound_logic_backtest/backtest_fix.py, variant E_med_up; scored on cases landed by first-arrival week):
--   booked    open WRO (nothing received, arrival date ahead): expected cases spread from the ETA week
--             by booked_rates (60% that week, 12% +1, 10% +2, ...; 16% never).
--   overdue   open WRO whose arrival date has passed: expected cases spread over the forecast weeks by
--             overdue_rates, by weeks late (9+ weeks late = 0).
--   forecast  zero through the brand's last booked week (an overdue WRO blocks week 1); unbooked shipments
--             never land before week 2 (earliest_wi); every forecast shipment x uplift. The engine zeroes a
--             forecast shipment in any week the brand starts at or above target (user rule 11/10).
--     TYPE1_CADENCE   live, >= 3 arrived WROs (brand x arrival week) in 180 days: median of the last 3,
--                     every average gap between them. History leaves out the brand's first-ever arrival
--                     week (launch stock-up); packaging lines stay in (user 11/10).
--     TYPE2_PEER      live, fewer: gap = its L12M GMV quartile's median type-1 gap; size = own weekly
--                     demand x the quartile's median (type-1 size / weekly demand).
--     TYPE3_ACTIVATION not live: first shipment = target x t3_adherence x t3_hit_rate in go-live week + t3_slip,
--                     then the peer rule x t3_hit_rate. A not-live brand with an open WRO is treated as
--                     going live (hit = 1) and runs the peer rule after its last booked week.
--                     Placeholder brands (brand_token 'PH-<go-live week>', golive_basis CAPACITY_PLACEHOLDER) come
--                     from the Capacity plan net of known go-lives and follow the same type 3 rules.
-- DEMAND for not-live brands (known + placeholder) x Faire Source lift from go-live: fs_lift_early for weeks
-- 0-12, fs_lift_late after. Placeholder demand = L12M $ / 52 x ph_fbf_share x known not-live cases per $.
-- WRO lines count on the dashboard basis: every SKU line; a non-Faire SKU takes the brand of its ShipBob
-- account when that account maps to one brand; URO re-receives kept; cancelled WROs dropped.
WITH
cfg AS (
  SELECT CURRENT_DATE()                                                        AS asof,
         DATEADD(day, MOD(8 - DAYOFWEEKISO(CURRENT_DATE()), 7), CURRENT_DATE()) AS first_wk,
         15                 AS horizon_weeks,
         DATEADD(week, 7, CURRENT_DATE()) AS default_golive,   -- no usable tracker / SF date: workbook's 7-week placeholder
         14                 AS sf_min_lead_days,               -- SF desired go-live used only if 14+ days out
         3                  AS cadence_min_events,
         180                AS cadence_lookback_days,
         8                  AS peer_demand_weeks,
         1                  AS earliest_wi,                    -- unbooked shipments land from week 2 (wi 1)
         1.15               AS uplift,                         -- on forecast shipments only
         0.75               AS t3_hit_rate,                    -- share of expected go-lives that land a first WRO (user 12/14: 0.75)
         0.46               AS t3_adherence,                   -- first-WRO cases / target for brands that went live
         -1                 AS t3_slip_weeks,                  -- first WRO lands this many weeks vs go-live week
         1.34               AS fs_lift_early,                  -- Faire Source GMV lift on not-live brand demand, go-live
         1.27               AS fs_lift_late,                   --   weeks 0-12 / 13+ (Q4 scorecard cohort lift x 0.9 holdout)
         13                 AS fs_lift_early_weeks,
         0.80               AS ph_fbf_share                    -- placeholder brands: share of L12M GMV moved to FbF
),
-- Capacity plan ("FBF Warehouse Capacity + Onboarding Pacing - 2027", Capacity tab rows 5 / 45 / 50):
-- brands activated and L12M $ GMV activated per go-live week. HARDCODED 12/14/26 until the feed sheet syncs.
cap_plan(wk, brands, gmv) AS (SELECT * FROM VALUES
  (DATE '2026-12-14',  4,  1186328), (DATE '2026-12-21',  2,   265820), (DATE '2026-12-28', 11, 18520682),
  (DATE '2027-01-04', 26, 25203064), (DATE '2027-01-11', 39, 28882951), (DATE '2027-01-18',  6,  6194798),
  (DATE '2027-01-25',  8,  4646375), (DATE '2027-02-01',  4,  2969651), (DATE '2027-02-08',  6,  3974310),
  (DATE '2027-02-15', 10,  5912644), (DATE '2027-02-22',  5,  3291396), (DATE '2027-03-01',  8,  4952790),
  (DATE '2027-03-08',  8,  5710493), (DATE '2027-03-15', 15,  9344533), (DATE '2027-03-22',  9,  5726543)),
-- landing shares by week after the reference week (k = 0..4), fit on Mondays 9/1/25-8/17/26, case-weighted
booked_rates(k, r) AS (SELECT * FROM VALUES (0, 0.6003), (1, 0.1167), (2, 0.1038), (3, 0.0077), (4, 0.0146)),
overdue_rates(bkt, k, r) AS (SELECT * FROM VALUES
  ('1', 0, 0.611), ('1', 1, 0.172), ('1', 2, 0.070), ('1', 3, 0.011), ('1', 4, 0.012),
  ('2', 0, 0.576), ('2', 1, 0.060), ('2', 2, 0.041), ('2', 3, 0.010), ('2', 4, 0.028),
  ('3-4', 0, 0.147), ('3-4', 1, 0.074), ('3-4', 2, 0.055), ('3-4', 3, 0.041), ('3-4', 4, 0.002),
  ('5-8', 0, 0.065), ('5-8', 1, 0.048), ('5-8', 4, 0.003)),
excluded(brand_token) AS (SELECT * FROM VALUES ('b_l6uefqr6ya'), ('b_af78bqmcbg')),  -- Hasbro, Mattel (user, Aug 2026)
weeks AS (
  SELECT ROW_NUMBER() OVER (ORDER BY SEQ4()) - 1 AS wi
  FROM TABLE(GENERATOR(ROWCOUNT => 15))
),
wk AS (SELECT w.wi, DATEADD(week, w.wi, c.first_wk) AS wk FROM weeks w CROSS JOIN cfg c),
kk AS (SELECT ROW_NUMBER() OVER (ORDER BY SEQ4()) - 1 AS k FROM TABLE(GENERATOR(ROWCOUNT => 40))),

-- ---------------- brand universe + go-live ----------------
live AS (   -- currently on FbF; go-live = first FbF status start
  SELECT brand_token, MIN(status_start_at)::DATE AS golive
  FROM analytics.proj_fulfilled_by_faire.brand_fulfillment_status_log
  WHERE is_on_fbf
  GROUP BY 1
  HAVING MAX(IFF(has_current_status AND is_on_fbf, 1, 0)) = 1
),
funnel_raw AS (   -- Ops' Brand Tracker (Onboarding Tracker tab via "Funnel ETL Upload"), synced by Fivetran;
                  -- dates are hand-typed text
  SELECT TRIM(brand_token) AS brand_token, TRIM(status) AS status,
         TRIM(est_go_live_date::VARCHAR) AS raw
  FROM analytics.google_drive.fbf_onboarding_funnel_sheet_1
  WHERE STARTSWITH(TRIM(brand_token), 'b_')
),
funnel AS (
  SELECT f.brand_token, f.status, f.raw,
         COALESCE(
           TRY_TO_DATE(f.raw, 'MM/DD/YYYY'),
           IFF(REGEXP_LIKE(f.raw, '^[0-9]{1,2}/[0-9]{1,2}/[0-9]{2}$'), TRY_TO_DATE(f.raw, 'MM/DD/YY'), NULL),
           IFF(REGEXP_LIKE(f.raw, '^[0-9]{5}$'), DATEADD(day, f.raw::INT, DATE '1899-12-30'), NULL),
           IFF(REGEXP_LIKE(f.raw, '^[0-9]{1,2}/[0-9]{1,2}$'),   -- no year: this year, or next year if >60 days past
               IFF(TRY_TO_DATE(f.raw || '/' || YEAR(c.asof), 'MM/DD/YYYY') < DATEADD(day, -60, c.asof),
                   DATEADD(year, 1, TRY_TO_DATE(f.raw || '/' || YEAR(c.asof), 'MM/DD/YYYY')),
                   TRY_TO_DATE(f.raw || '/' || YEAR(c.asof), 'MM/DD/YYYY')), NULL)
         ) AS est
  FROM funnel_raw f CROSS JOIN cfg c
),
notlive AS (
  SELECT f.brand_token,
         MAX(f.est) AS est
  FROM funnel f
  WHERE f.status IN ('0 - MSA SIGNED', '1- Onboarding / Setup', '2 - First Shipment Sent', '3 - Receiving at WH')
    AND f.brand_token NOT IN (SELECT brand_token FROM live)
  GROUP BY 1
),
sf_opp AS (   -- latest Closed Won FbF opportunity per brand: desired go-live, split catalog, committed % of GMV
  SELECT token__c AS brand_token, desired_go_live_date__c AS sf_golive,
         COALESCE(split_catalog__c, FALSE) AS is_split, percent_of_gmv_fb_f__c AS pct_gmv_fbf
  FROM analytics.salesforce.opportunity
  WHERE recordtypeid = '012Vt000004zckRIAQ' AND stagename ILIKE '%Closed Won%' AND NOT COALESCE(isdeleted, FALSE)
  QUALIFY ROW_NUMBER() OVER (PARTITION BY token__c ORDER BY createddate DESC) = 1
),
universe AS (   -- not-live go-live = Activation tab "Est. Go Live (adj)": tracker date, else SF desired go-live
                -- when 14+ days out, else today + 7 weeks
  SELECT brand_token, TRUE AS is_live, golive, 'ACTUAL' AS golive_basis FROM live
  UNION ALL
  SELECT n.brand_token, FALSE,
         CASE WHEN n.est >= c.asof THEN n.est
              WHEN s.sf_golive >= DATEADD(day, c.sf_min_lead_days, c.asof) THEN s.sf_golive
              ELSE c.default_golive END,
         CASE WHEN n.est >= c.asof THEN 'ESTIMATE'
              WHEN s.sf_golive >= DATEADD(day, c.sf_min_lead_days, c.asof) THEN 'SF_DESIRED'
              ELSE 'DEFAULT' END
  FROM notlive n CROSS JOIN cfg c
  LEFT JOIN sf_opp s ON s.brand_token = n.brand_token
),
brand_known AS (
  SELECT u.*, b.name AS brand_name,
         DATEADD(day, MOD(8 - DAYOFWEEKISO(u.golive), 7), u.golive) AS golive_wk
  FROM universe u
  JOIN analytics.canonical.brands b ON b.token = u.brand_token
  WHERE u.brand_token NOT IN (SELECT brand_token FROM excluded)
),
gmv12 AS (   -- L12M marketplace GMV, for the peer bands and the capacity netting
  SELECT cb.token AS brand_token, SUM(oi.total_price_usd) AS gmv_l12m
  FROM analytics.canonical.brand_orders cbo
  JOIN analytics.canonical.order_items oi ON oi.brand_order_id = cbo.id
  JOIN analytics.canonical.brands cb ON cb.id = cbo.brand_id
  JOIN brand_known b ON b.brand_token = cb.token
  WHERE cbo.created_at >= DATEADD(month, -12, CURRENT_DATE()) AND cbo.created_at < CURRENT_DATE()
    AND cbo.state <> 'CANCELED' AND oi.state <> 'CANCELED'
  GROUP BY 1),
-- ---------------- placeholder brands: capacity plan net of known go-lives ----------------
-- cumulative placeholders in week w = the smallest (cumulative capacity - cumulative known go-lives) from w to the
-- horizon end, floored at 0, so known + placeholders never run ahead of capacity and equal it at the end (same for
-- $ vs known L12M GMV); each week's increase is one placeholder row. Brand count is the floor: a week's placeholder $
-- is at least its brands x that week's capacity $ per brand.
known_act AS (
  SELECT b.golive_wk AS wk, COUNT(*) AS n, SUM(COALESCE(g.gmv_l12m, 0)) AS gmv
  FROM brand_known b LEFT JOIN gmv12 g ON g.brand_token = b.brand_token
  WHERE NOT b.is_live GROUP BY 1),
cap_cum AS (
  SELECT w.wk, cp.brands AS cap_n, cp.gmv AS cap_gmv,
         GREATEST(0, MIN(x.gap_n)   OVER (ORDER BY w.wk ROWS BETWEEN CURRENT ROW AND UNBOUNDED FOLLOWING)) AS cum_n,
         GREATEST(0, MIN(x.gap_gmv) OVER (ORDER BY w.wk ROWS BETWEEN CURRENT ROW AND UNBOUNDED FOLLOWING)) AS cum_gmv
  FROM wk w
  LEFT JOIN cap_plan cp ON cp.wk = w.wk
  JOIN (SELECT w2.wk,
               SUM(COALESCE(cp2.brands, 0)) OVER (ORDER BY w2.wk) - SUM(COALESCE(k.n, 0))   OVER (ORDER BY w2.wk) AS gap_n,
               SUM(COALESCE(cp2.gmv, 0))    OVER (ORDER BY w2.wk) - SUM(COALESCE(k.gmv, 0)) OVER (ORDER BY w2.wk) AS gap_gmv
        FROM wk w2 LEFT JOIN cap_plan cp2 ON cp2.wk = w2.wk LEFT JOIN known_act k ON k.wk = w2.wk) x ON x.wk = w.wk),
placeholder AS (
  SELECT 'PH-' || TO_CHAR(wk, 'YYYY-MM-DD') AS brand_token, wk, ph_n,
         GREATEST(ph_gmv, ph_n * COALESCE(cap_gmv / NULLIF(cap_n, 0), 0)) AS ph_gmv
  FROM (SELECT wk, cap_n, cap_gmv,
               cum_n   - COALESCE(LAG(cum_n)   OVER (ORDER BY wk), 0) AS ph_n,
               cum_gmv - COALESCE(LAG(cum_gmv) OVER (ORDER BY wk), 0) AS ph_gmv
        FROM cap_cum)
  WHERE ph_n > 0 OR ph_gmv > 0),
brand AS (
  SELECT brand_token, is_live, golive, golive_basis, brand_name, golive_wk,
         FALSE AS is_placeholder, NULL::FLOAT AS ph_n, NULL::FLOAT AS ph_gmv
  FROM brand_known
  UNION ALL
  SELECT brand_token, FALSE, wk, 'CAPACITY_PLACEHOLDER',
         'Placeholder: ' || CAST(ph_n AS INT)::VARCHAR || ' brands, wk of ' || TO_CHAR(wk, 'MM/DD'), wk, TRUE, ph_n, ph_gmv
  FROM placeholder
),

-- ---------------- WRO lines (raw ShipBob) ----------------
wro_hist AS (   -- first arrival = earliest 'Arrived At Hub' / 'Partially Arrived At Hub' event (legacy flattener rule)
  SELECT user_id::VARCHAR AS user_id, wro_id::VARCHAR AS wro_id,
         MIN(IFF(status IN ('Arrived At Hub', 'Partially Arrived At Hub'), status_at, NULL)) AS first_arrived_at
  FROM analytics.raw_shipbob.shipbob_warehouse_receiving_order_status_history
  GROUP BY 1, 2),
wro_line AS (
  SELECT o.wro_id::VARCHAR AS wro_id, o.user_id::VARCHAR AS user_id, i.sku, o.status,
         o.purchase_order_number AS po, o.expected_arrival_date::DATE AS eta, h.first_arrived_at,
         COALESCE(i.expected_quantity, 0) AS exp_cases, COALESCE(i.received_quantity, 0) AS rec_cases
  FROM analytics.raw_shipbob.shipbob_warehouse_receiving_order_items i
  JOIN analytics.raw_shipbob.shipbob_warehouse_receiving_orders o
    ON o.wro_id = i.wro_id AND o.user_id::VARCHAR = i.user_id::VARCHAR
  LEFT JOIN wro_hist h ON h.wro_id = o.wro_id::VARCHAR AND h.user_id = o.user_id::VARCHAR),
wro_sku AS (
  SELECT l.*, b.token AS sku_brand
  FROM wro_line l
  LEFT JOIN analytics.canonical.product_options po ON po.token = l.sku
  LEFT JOIN analytics.canonical.products cp ON cp.id = po.product_id
  LEFT JOIN analytics.canonical.brands b ON b.id = cp.brand_id),
acct AS (   -- ShipBob account -> brand when every Faire SKU ever received there belongs to one brand
  SELECT user_id, MAX(sku_brand) AS brand_token
  FROM wro_sku WHERE sku_brand IS NOT NULL GROUP BY 1 HAVING COUNT(DISTINCT sku_brand) = 1),
wro AS (
  SELECT s.wro_id, COALESCE(s.sku_brand, a.brand_token) AS brand_token,
         MAX(s.status) AS status, MAX(s.po) AS po, MAX(s.eta) AS eta, MIN(s.first_arrived_at) AS first_arrived_at,
         SUM(s.exp_cases) AS exp_cases, SUM(s.rec_cases) AS rec_cases
  FROM wro_sku s LEFT JOIN acct a ON a.user_id = s.user_id
  WHERE COALESCE(s.sku_brand, a.brand_token) IS NOT NULL
  GROUP BY 1, 2
  HAVING NOT COALESCE(MAX(s.status), '') ILIKE 'cancel%'),
events AS (   -- one arrived-WRO event = brand x first-arrival week
  SELECT brand_token, DATE_TRUNC('week', first_arrived_at)::DATE AS arr_wk, SUM(rec_cases) AS cases
  FROM wro
  WHERE first_arrived_at < CURRENT_DATE() AND rec_cases > 0
  GROUP BY 1, 2),
cad_events AS (   -- type-1 history leaves out the brand's first-ever arrival week (launch stock-up); packaging stays in
  SELECT brand_token, arr_wk, cases
  FROM events
  QUALIFY ROW_NUMBER() OVER (PARTITION BY brand_token ORDER BY arr_wk) > 1),
open_wro AS (   -- booked, nothing arrived or received yet, with a real arrival date
  SELECT w.brand_token, w.wro_id, w.exp_cases,
         DATEDIFF(week, c.first_wk, DATE_TRUNC('week', w.eta)::DATE) AS eta_wi
  FROM wro w CROSS JOIN cfg c
  WHERE w.first_arrived_at IS NULL AND w.rec_cases = 0 AND w.exp_cases > 0
    AND w.eta < '9999-01-01' AND NOT COALESCE(w.status, '') ILIKE 'complet%'),
booked_raw AS (SELECT brand_token, eta_wi AS wi, SUM(exp_cases) AS cases
               FROM open_wro WHERE eta_wi BETWEEN 0 AND 14 GROUP BY 1, 2),
wro_rows AS (
  SELECT b.brand_token, b.wi + r.k AS wi, SUM(b.cases * r.r) AS booked_cases, 0 AS overdue_cases
  FROM booked_raw b JOIN booked_rates r ON b.wi + r.k <= 14 GROUP BY 1, 2
  UNION ALL
  SELECT o.brand_token, r.k AS wi, 0, SUM(o.exp_cases * r.r)
  FROM open_wro o
  JOIN overdue_rates r ON r.bkt = CASE WHEN -o.eta_wi = 1 THEN '1' WHEN -o.eta_wi = 2 THEN '2'
                                       WHEN -o.eta_wi <= 4 THEN '3-4' WHEN -o.eta_wi <= 8 THEN '5-8' END
  WHERE o.eta_wi < 0 GROUP BY 1, 2),
wro_bw AS (SELECT brand_token, wi, SUM(booked_cases) AS booked_cases, SUM(overdue_cases) AS overdue_cases
           FROM wro_rows GROUP BY 1, 2),
block AS (   -- forecast shipments stay at 0 through this week index
  SELECT brand_token, GREATEST(MAX(IFF(eta_wi BETWEEN 0 AND 14, eta_wi, -1)), MAX(IFF(eta_wi < 0, 0, -1))) AS block_wi
  FROM open_wro GROUP BY 1),

-- ---------------- SKU replen target + start position (workbook "Data - Replenishment Target") ----------------
uni AS (
  SELECT po.id AS product_option_id, po.token AS product_option_token, po.product_token, po.product_id,
         po.brand_token, po.physical_measurements_id
  FROM analytics.production.product_options po
  JOIN analytics.production.products p ON p.id = po.product_id
  JOIN brand w ON w.brand_token = po.brand_token
  WHERE po.state IN ('FOR_SALE','SALES_PAUSED') AND po.lifecycle_state = 'PUBLISHED'
    AND p.state IN ('FOR_SALE','SALES_PAUSED')),
mart AS (
  SELECT product_option_token, brand_token, num_units_per_case,
         current_orderable_inventory, lookback_target, forecast_target, lead_time_weeks,
         sku_state, l6m_gmv_usd, forecast_run_date, forecast_as_of_week,
         forecast_model_family
  FROM analytics.proj_fulfilled_by_faire.fbf_replen_mart
  QUALIFY ROW_NUMBER() OVER (PARTITION BY product_option_token
                             ORDER BY current_orderable_inventory DESC NULLS LAST) = 1),
blt AS (SELECT brand_token, AVG(lead_time_weeks) AS lt FROM mart GROUP BY 1),
strat AS (
  SELECT product_option_token, fulfillment_strategy
  FROM analytics.catalogs.product_option_fulfillment_strategy
  QUALIFY ROW_NUMBER() OVER (PARTITION BY product_option_token ORDER BY updated_at DESC, id DESC) = 1),
ever_fbf AS (
  SELECT DISTINCT cpo.token AS product_option_token
  FROM analytics.production.fulfilled_by_faire_details d
  JOIN analytics.canonical.order_items oi ON oi.brand_order_id = d.brand_order_id
  JOIN analytics.canonical.product_options cpo ON cpo.id = oi.product_option_id),
ever_wro AS (SELECT DISTINCT l.sku AS product_option_token FROM wro_line l WHERE l.rec_cases > 0),
prod AS (SELECT token AS product_token, num_units_per_case FROM analytics.canonical.products),
-- Per-location available and on-hand units for fallback SKUs missing from fbf_replen_mart:
--   MLI Phase 2+ (FULFILLED_BY_FAIRE_MULTI_LOCATION / NULL): Faire-managed locations only (isolates warehouse
--     stock from brand-location stock and avoids NULL rollups when a brand location is untracked).
--   Legacy (FULFILLED_BY_FAIRE): warehouse units sit on the brand-managed location until migrated.
loc_inv AS (
  SELECT l.product_option_token,
         SUM(IFF(il.managed_by = 'FAIRE', l.available_units, NULL))          AS faire_available_units,
         SUM(IFF(il.managed_by = 'FAIRE', l.replicated_on_hand_units, NULL)) AS faire_on_hand_units,
         SUM(IFF(il.managed_by = 'BRAND', l.available_units, NULL))          AS legacy_available_units
  FROM analytics.catalogs.product_option_location_available_inventory_units l
  JOIN analytics.catalogs.inventory_locations il
    ON il.token = l.inventory_location_token AND il.brand_token = l.brand_token
  JOIN uni u ON u.product_option_token = l.product_option_token AND u.brand_token = l.brand_token
  GROUP BY 1),
sales AS (
  SELECT cpo.token AS product_option_token, DATE_TRUNC('week', oi.created_at::date) AS wk,
         SUM(oi.quantity) AS units, SUM(oi.total_price_usd) AS gmv
  FROM analytics.canonical.order_items oi
  JOIN analytics.canonical.product_options cpo ON cpo.id = oi.product_option_id
  JOIN uni u ON u.product_option_token = cpo.token
  WHERE oi.created_at >= DATEADD('week',-26,CURRENT_DATE()) AND NOT COALESCE(oi.is_canceled,FALSE)
  GROUP BY 1,2),
agg AS (
  SELECT product_option_token,
         SUM(gmv) AS gmv_26w,
         SUM(gmv)/NULLIF(SUM(units),0) AS asp,
         SUM(units) AS u26,
         SUM(IFF(wk >= DATE_TRUNC('week', DATEADD('week',-12,CURRENT_DATE())), units, 0)) AS u12,
         SUM(IFF(wk >= DATE_TRUNC('week', DATEADD('week', -8,CURRENT_DATE())), units, 0)) AS u8,
         SUM(IFF(wk >= DATE_TRUNC('week', DATEADD('week', -4,CURRENT_DATE())), units, 0)) AS u4,
         SQRT(GREATEST((SUM(units*units)-(SUM(units)*SUM(units))/26.0)/25.0,0)) AS wstd
  FROM sales GROUP BY 1),
hz AS (SELECT u.product_option_token, COALESCE(blt.lt,4)+8 AS horizon_weeks, COALESCE(blt.lt,4) AS L
       FROM uni u LEFT JOIN blt ON blt.brand_token = u.brand_token),
-- Pin primary forecast release (CUR) to fbf_replen_mart's accepted (forecast_run_date,
-- forecast_as_of_week, forecast_model_family). Never jump independently to a newer partial Monday
-- publish, refuse same-date V2/V3 mismatches, and preserve mixed V3 artifact names per option.
mart_fcst_distinct AS (
  SELECT forecast_run_date::DATE AS run_date,
         forecast_as_of_week::DATE AS as_of_week,
         LOWER(NULLIF(TRIM(forecast_model_family), '')) AS model_family
  FROM mart
  WHERE forecast_run_date IS NOT NULL
  GROUP BY 1, 2, 3),
mart_fcst_single AS (
  SELECT MIN(run_date) AS run_date,
         MIN(as_of_week) AS as_of_week,
         MIN(model_family) AS model_family
  FROM mart_fcst_distinct
  HAVING COUNT(DISTINCT run_date) = 1
     AND COUNT(DISTINCT as_of_week) <= 1
     AND COUNT(DISTINCT model_family) = 1
     AND MIN(model_family) IN ('v2', 'v3')),
mart_fcst_unique_vintage AS (
  SELECT f.run_date::DATE AS run_date,
         m.model_family,
         MIN(f.as_of_week::DATE) AS as_of_week
  FROM analytics.etl_datascience.fbf_demand_forecasts_weekly f
  JOIN mart_fcst_single m
    ON f.run_date = m.run_date
   AND m.as_of_week IS NULL
   AND CASE
         WHEN TRIM(f.model_version) = 'df_weekly_v2' THEN 'v2'
         WHEN NULLIF(TRIM(f.model_version), '') IS NOT NULL THEN 'v3'
       END = m.model_family
  GROUP BY 1, 2
  HAVING COUNT(DISTINCT f.as_of_week::DATE) = 1),
cur_fcst_pin AS (
  SELECT m.run_date AS cur_run,
         COALESCE(m.as_of_week, v.as_of_week) AS cur_as_of_week,
         m.model_family AS cur_model_family
  FROM mart_fcst_single m
  LEFT JOIN mart_fcst_unique_vintage v
    ON v.run_date = m.run_date
   AND v.model_family = m.model_family
  WHERE COALESCE(m.as_of_week, v.as_of_week) IS NOT NULL),
prior_fcst_candidates AS (
  SELECT DISTINCT f.run_date::DATE AS old_run,
                  f.as_of_week::DATE AS old_as_of_week,
                  c.cur_model_family AS old_model_family
  FROM analytics.etl_datascience.fbf_demand_forecasts_weekly f
  JOIN cur_fcst_pin c
    ON f.run_date < c.cur_run
   AND f.as_of_week::DATE < c.cur_as_of_week
   AND CASE
         WHEN TRIM(f.model_version) = 'df_weekly_v2' THEN 'v2'
         WHEN NULLIF(TRIM(f.model_version), '') IS NOT NULL THEN 'v3'
       END = c.cur_model_family),
prior_fcst_pin AS (
  SELECT old_run, old_as_of_week, old_model_family
  FROM prior_fcst_candidates
  QUALIFY ROW_NUMBER() OVER (ORDER BY old_as_of_week DESC, old_run DESC) = 1),
fcst_release_keys AS (
  SELECT 'CUR' AS release_role,
         cur_run AS run_date,
         cur_as_of_week AS as_of_week,
         cur_model_family AS model_family
  FROM cur_fcst_pin
  UNION ALL
  SELECT 'OLD' AS release_role,
         old_run AS run_date,
         old_as_of_week AS as_of_week,
         old_model_family AS model_family
  FROM prior_fcst_pin),
-- Deduplicate same-release replays/duplicates at (release, option, forecast_week_start) once for all
-- consumers (fw, fc_brand, sku_fc), keeping the freshest prediction_timestamp deterministically.
-- Matches on model family ('v2' vs 'v3'), never exact model_version, so legitimate multi-artifact
-- V3 releases under #80770 keep every option's row while same-date V2/V3 mismatches are refused.
fcst_rows AS (
  SELECT rk.release_role,
         u.brand_token,
         f.product_option_token,
         f.forecast_week_start::DATE AS wk,
         f.predicted_gmv
  FROM analytics.etl_datascience.fbf_demand_forecasts_weekly f
  JOIN fcst_release_keys rk
    ON f.run_date = rk.run_date
   AND f.as_of_week::DATE = rk.as_of_week
   AND CASE
         WHEN TRIM(f.model_version) = 'df_weekly_v2' THEN 'v2'
         WHEN NULLIF(TRIM(f.model_version), '') IS NOT NULL THEN 'v3'
       END = rk.model_family
  JOIN uni u ON u.product_option_token = f.product_option_token
  QUALIFY ROW_NUMBER() OVER (
    PARTITION BY rk.release_role, f.product_option_token, f.forecast_week_start::DATE
    ORDER BY TRY_TO_TIMESTAMP_NTZ(f.prediction_timestamp) DESC NULLS LAST,
             f.prediction_timestamp DESC NULLS LAST,
             f.model_version DESC NULLS LAST,
             f.prediction_source DESC NULLS LAST,
             f.horizon ASC NULLS LAST,
             f.predicted_gmv DESC NULLS LAST
  ) = 1),
fw AS (
  SELECT f.product_option_token, f.predicted_gmv / NULLIF(a.asp, 0) AS units_wk,
         ROW_NUMBER() OVER (PARTITION BY f.product_option_token ORDER BY f.wk) AS wk_idx
  FROM fcst_rows f
  JOIN agg a ON a.product_option_token = f.product_option_token
  WHERE f.release_role = 'CUR' AND a.asp > 0),
fcst AS (
  SELECT fw.product_option_token,
         SUM(IFF(fw.wk_idx <= FLOOR(hz.horizon_weeks), fw.units_wk, 0)) AS cum_full,
         MAX(IFF(fw.wk_idx = FLOOR(hz.horizon_weeks)+1, fw.units_wk, NULL)) AS next_wk_units,
         MAX(hz.horizon_weeks) AS horizon_weeks
  FROM fw JOIN hz ON hz.product_option_token = fw.product_option_token
  GROUP BY 1),
lb AS (
  SELECT product_option_token, GREATEST(u4/4.0, u8/8.0, u12/12.0, u26/26.0) AS wk_units
  FROM agg WHERE u26 > 0),
-- split-catalog SKU list = pricing calculator "parameter depth" (Mode c36320b12222, Brand Order Split Rate):
-- addressable SKUs (not bulky, made to order or customized) ranked by L12M US GMV, kept while the GMV of the
-- SKUs ranked above stays under the brand's Salesforce committed % of GMV
us_states(state) AS (SELECT * FROM VALUES
  ('BACKORDERED'), ('DAMAGED_OR_MISSING'), ('DELIVERED'), ('MARKDOWN'), ('SHIPPED'), ('WAITING_ON_SHIPPING'),
  ('PENDING_RETAILER_CONFIRMATION'), ('RETURN_CLAWED_BACK'), ('RETURN_CLOSED'), ('RETURN_CLAWED_BACK_INVOICE'),
  ('RETURN_CLAWED_BACK_PAYMENT'), ('RETURN_CLAWED_BACK_PAYMENT_CANCELED'), ('RETURN_DELIVERED'), ('RETURN_PROCESSED'),
  ('RETURN_REQUESTED'), ('RETURN_SHIPPED')),
us_oi AS (
  SELECT oi.id AS order_item_id, oi.product_option_id, oi.total_price_usd * (1 - COALESCE(oi.discount_percentage / 100.0, 0)) AS gmv
  FROM analytics.canonical.order_items oi
  JOIN analytics.canonical.retailers r ON r.id = oi.retailer_id
  JOIN uni u ON u.product_option_id = oi.product_option_id
  WHERE oi.created_at >= DATEADD(day, -365, CURRENT_DATE()) AND oi.created_at < CURRENT_DATE()
    AND oi.state IN (SELECT state FROM us_states) AND r.country = 'USA'),
us_gmv AS (SELECT product_option_id, SUM(gmv) AS gmv_l12m_us FROM us_oi GROUP BY 1),
customized AS (SELECT DISTINCT o.product_option_id FROM us_oi o
               JOIN analytics.production.item_customizations ic ON ic.order_item_id = o.order_item_id),
mto AS (SELECT product_id FROM uni GROUP BY 1 HAVING COUNT(*) > 100),
bulky AS (
  SELECT u.product_option_id FROM uni u JOIN analytics.production.physical_measurements pm ON pm.id = u.physical_measurements_id
  WHERE pm.weight * CASE pm.mass_unit WHEN 'GRAMS' THEN 0.00220462 WHEN 'OUNCES' THEN 0.0625 ELSE 1 END > 50
     OR GREATEST(COALESCE(pm.length, 0), COALESCE(pm.width, 0), COALESCE(pm.height, 0))
        * IFF(pm.distance_unit = 'CENTIMETERS', 0.393701, 1) > 48),
split_pick AS (
  SELECT x.product_option_token,
         (x.cum - x.g) / NULLIF(x.tot, 0) < x.pct_gmv_fbf / 100.0 AS in_split
  FROM (SELECT u.product_option_token, s.pct_gmv_fbf, COALESCE(g.gmv_l12m_us, 0) AS g,
               SUM(COALESCE(g.gmv_l12m_us, 0)) OVER (PARTITION BY u.brand_token
                 ORDER BY COALESCE(g.gmv_l12m_us, 0) DESC, u.product_option_id ROWS UNBOUNDED PRECEDING) AS cum,
               SUM(COALESCE(g.gmv_l12m_us, 0)) OVER (PARTITION BY u.brand_token) AS tot
        FROM uni u
        JOIN sf_opp s ON s.brand_token = u.brand_token AND s.is_split AND s.pct_gmv_fbf IS NOT NULL
        LEFT JOIN us_gmv g ON g.product_option_id = u.product_option_id
        WHERE u.product_option_id NOT IN (SELECT product_option_id FROM customized)
          AND u.product_id NOT IN (SELECT product_id FROM mto)
          AND u.product_option_id NOT IN (SELECT product_option_id FROM bulky)) x),
sku AS (
  SELECT
    u.brand_token, u.product_option_token,
    -- Matches fbf_replen_mart's Phase 2 MLI rule: MLI tags every option of a migrated brand, so
    -- FULFILLED_BY_FAIRE_MULTI_LOCATION (or NULL after strategy deprecation, FBF-344925) only
    -- counts as 'in the warehouse' when Faire holds stock or 0-on-hand oversell.
    COALESCE(m.sku_state,
      CASE WHEN s.fulfillment_strategy = 'FULFILLED_BY_FAIRE' THEN 'in the warehouse'
           WHEN (s.fulfillment_strategy = 'FULFILLED_BY_FAIRE_MULTI_LOCATION'
                 OR s.fulfillment_strategy IS NULL)
                AND (COALESCE(loc.faire_on_hand_units, 0) > 0
                     OR COALESCE(loc.faire_available_units, 0) < 0)
             THEN 'in the warehouse'
           WHEN ef.product_option_token IS NOT NULL OR ew.product_option_token IS NOT NULL
             THEN 'used to be in the warehouse'
           ELSE 'never sent to warehouse' END) AS sku_state,
    COALESCE(NULLIF(m.num_units_per_case,0), NULLIF(p.num_units_per_case,0), 1) AS upc,
    CASE
      WHEN m.product_option_token IS NOT NULL
        THEN CEIL(COALESCE(m.forecast_target, m.lookback_target, 0) / COALESCE(NULLIF(m.num_units_per_case,0),1))
      WHEN fc.product_option_token IS NOT NULL
        THEN CEIL((fc.cum_full + (fc.horizon_weeks - FLOOR(fc.horizon_weeks)) * COALESCE(fc.next_wk_units,0)
                   + ROUND(1.645*COALESCE(a.wstd,0)*SQRT(hz.L+4),0)) / COALESCE(NULLIF(p.num_units_per_case,0),1))
      WHEN lb.product_option_token IS NOT NULL
        THEN CEIL((lb.wk_units * hz.horizon_weeks + ROUND(1.645*COALESCE(a.wstd,0)*SQRT(hz.L+4),0))
                  / COALESCE(NULLIF(p.num_units_per_case,0),1))
      ELSE 0 END AS target_cases,
    CASE
      WHEN m.product_option_token IS NOT NULL
        THEN IFF(m.sku_state = 'in the warehouse', COALESCE(m.current_orderable_inventory, 0), 0)
      WHEN sku_state <> 'in the warehouse'
        THEN 0
      WHEN s.fulfillment_strategy = 'FULFILLED_BY_FAIRE'
        THEN COALESCE(loc.legacy_available_units, 0)
      ELSE COALESCE(loc.faire_available_units, 0) END AS orderable_units,
    so.is_split, sp.in_split
  FROM uni u
  LEFT JOIN mart m ON m.product_option_token = u.product_option_token
  LEFT JOIN strat s ON s.product_option_token = u.product_option_token
  LEFT JOIN ever_fbf ef ON ef.product_option_token = u.product_option_token
  LEFT JOIN ever_wro ew ON ew.product_option_token = u.product_option_token
  LEFT JOIN prod p ON p.product_token = u.product_token
  LEFT JOIN loc_inv loc ON loc.product_option_token = u.product_option_token
  LEFT JOIN fcst fc ON fc.product_option_token = u.product_option_token
  LEFT JOIN lb ON lb.product_option_token = u.product_option_token
  LEFT JOIN hz ON hz.product_option_token = u.product_option_token
  LEFT JOIN agg a ON a.product_option_token = u.product_option_token
  LEFT JOIN sf_opp so ON so.brand_token = u.brand_token AND so.is_split AND so.pct_gmv_fbf IS NOT NULL
  LEFT JOIN split_pick sp ON sp.product_option_token = u.product_option_token),
brand_target AS (   -- split-catalog brands: first-inbound SKUs outside the committed-% list are dropped
  SELECT brand_token,
         SUM(target_cases)               AS target_cases,
         SUM(orderable_units / upc)      AS start_cases
  FROM sku
  WHERE sku_state <> 'never sent to warehouse'
     OR (target_cases > 0 AND (is_split IS NULL OR COALESCE(in_split, FALSE)))
  GROUP BY 1),

-- ---------------- weekly demand cases (workbook "Data-Forecast" x cases-per-$) ----------------
fc_brand AS (
  SELECT brand_token, wk, release_role, SUM(predicted_gmv) AS gmv
  FROM fcst_rows
  GROUP BY 1, 2, 3),
flat AS (
  SELECT brand_token, SUM(COALESCE(max_avg_weekly_demand,0) * COALESCE(gmv_per_unit,0)) AS wk_gmv
  FROM analytics.proj_fulfilled_by_faire.fbf_replen_mart GROUP BY 1),
cpu AS (   -- cases per $ of GMV, all orders since Dec 2024 (workbook RP: PICKABLE_UNITS / GMV_USD)
  SELECT cb.token AS brand_token,
         SUM(oi.quantity / NULLIF(COALESCE(p.num_units_per_case, 1), 0)) / NULLIF(SUM(oi.total_price_usd), 0) AS cases_per_usd
  FROM analytics.canonical.brand_orders cbo
  JOIN analytics.canonical.order_items oi ON oi.brand_order_id = cbo.id
  JOIN analytics.canonical.brands cb ON cb.id = cbo.brand_id
  JOIN brand b ON b.brand_token = cb.token
  JOIN analytics.canonical.product_options po ON po.id = oi.product_option_id
  JOIN analytics.canonical.products p ON p.id = po.product_id
  WHERE cbo.created_at >= '2024-12-01' AND cbo.created_at < CURRENT_DATE()
    AND cbo.state <> 'CANCELED' AND oi.state <> 'CANCELED'
  GROUP BY 1),
ph_cpu AS (   -- placeholder cases per $ = known not-live brands' rate, weighted by L12M GMV
  SELECT SUM(c.cases_per_usd * g.gmv_l12m) / NULLIF(SUM(g.gmv_l12m), 0) AS cases_per_usd
  FROM cpu c JOIN gmv12 g ON g.brand_token = c.brand_token
  JOIN brand_known b ON b.brand_token = c.brand_token
  WHERE NOT b.is_live AND c.cases_per_usd > 0),
bw0 AS (   -- not-live (known + placeholder) demand from go-live on x Faire Source lift
  SELECT b.brand_token, w.wi, w.wk,
         IFF(b.is_placeholder,
             IFF(w.wk >= b.golive_wk, b.ph_gmv / 52 * c.ph_fbf_share, 0),
             COALESCE(cur.gmv, old.gmv, fl.wk_gmv, 0))                                    AS base_gmv,
         IFF(b.is_placeholder, pc.cases_per_usd, COALESCE(cpu.cases_per_usd, 0))          AS cpu_,
         IFF(NOT b.is_live AND w.wk >= b.golive_wk,
             IFF(DATEDIFF(week, b.golive_wk, w.wk) < c.fs_lift_early_weeks, c.fs_lift_early, c.fs_lift_late), 1) AS fs_lift
  FROM brand b
  CROSS JOIN wk w
  CROSS JOIN cfg c
  CROSS JOIN ph_cpu pc
  LEFT JOIN fc_brand cur ON cur.brand_token = b.brand_token AND cur.wk = w.wk AND cur.release_role = 'CUR'
  LEFT JOIN fc_brand old ON old.brand_token = b.brand_token AND old.wk = w.wk AND old.release_role = 'OLD'
  LEFT JOIN flat fl ON fl.brand_token = b.brand_token
  LEFT JOIN cpu ON cpu.brand_token = b.brand_token),
bw AS (
  SELECT brand_token, wi, wk,
         base_gmv * fs_lift                       AS demand_gmv,
         base_gmv * fs_lift * COALESCE(cpu_, 0)   AS demand_cases
  FROM bw0),
dmd AS (   -- weekly demand used to size peer shipments: mean of the first N non-zero weeks from go-live on
  SELECT x.brand_token, AVG(x.demand_cases) AS dmd_wk
  FROM (SELECT bw.brand_token, bw.demand_cases,
               ROW_NUMBER() OVER (PARTITION BY bw.brand_token ORDER BY bw.wk) AS rn
        FROM bw JOIN brand b ON b.brand_token = bw.brand_token
        WHERE bw.demand_cases > 0 AND bw.wk >= b.golive_wk) x
  CROSS JOIN cfg c
  WHERE x.rn <= c.peer_demand_weeks
  GROUP BY 1),

-- ---------------- forecast shipments: type 1 cadence, type 2 peer, type 3 activation ----------------
last3 AS (
  SELECT e.*, ROW_NUMBER() OVER (PARTITION BY e.brand_token ORDER BY e.arr_wk DESC) AS rn
  FROM cad_events e CROSS JOIN cfg c
  WHERE e.arr_wk >= DATEADD(day, -c.cadence_lookback_days, c.asof)),
cad AS (
  SELECT brand_token, COUNT(*) AS n_events, MEDIAN(cases) AS size_cases,
         GREATEST(7, DATEDIFF(day, MIN(arr_wk), MAX(arr_wk)) / 2.0) AS interval_days,
         MAX(arr_wk) AS last_event_wk
  FROM last3 WHERE rn <= 3 GROUP BY 1),
last_ever AS (SELECT brand_token, MAX(arr_wk) AS last_event_wk FROM events GROUP BY 1),
ph_tgt AS (   -- placeholder target = weekly demand x known not-live brands' (target / weekly demand)
  SELECT SUM(t.target_cases) / NULLIF(SUM(d.dmd_wk), 0) AS tgt_to_dmd
  FROM brand_known b
  JOIN brand_target t ON t.brand_token = b.brand_token
  JOIN dmd d ON d.brand_token = b.brand_token
  WHERE NOT b.is_live AND t.target_cases > 0 AND d.dmd_wk > 0),
bstat AS (
  SELECT b.brand_token, b.is_live, b.golive_wk,
         COALESCE(cd.n_events, 0) >= (SELECT cadence_min_events FROM cfg) AND b.is_live AS is_cadence,
         cd.size_cases, cd.interval_days, cd.last_event_wk AS cad_last_wk, le.last_event_wk AS ever_last_wk,
         COALESCE(g.gmv_l12m, b.ph_gmv / GREATEST(b.ph_n, 1), 0) AS gmv_l12m,   -- placeholder: $ per brand
         COALESCE(d.dmd_wk, 0) AS dmd_wk,
         COALESCE(bl.block_wi, -1) AS block_wi,
         IFF(b.is_placeholder, COALESCE(d.dmd_wk, 0) * pt.tgt_to_dmd, COALESCE(t.target_cases, 0)) AS target_cases
  FROM brand b
  CROSS JOIN ph_tgt pt
  LEFT JOIN cad cd ON cd.brand_token = b.brand_token
  LEFT JOIN last_ever le ON le.brand_token = b.brand_token
  LEFT JOIN gmv12 g ON g.brand_token = b.brand_token
  LEFT JOIN dmd d ON d.brand_token = b.brand_token
  LEFT JOIN block bl ON bl.brand_token = b.brand_token
  LEFT JOIN brand_target t ON t.brand_token = b.brand_token),
peers AS (SELECT * FROM bstat WHERE is_cadence AND dmd_wk > 0),
cuts AS (
  SELECT PERCENTILE_CONT(0.25) WITHIN GROUP (ORDER BY gmv_l12m) AS c1,
         PERCENTILE_CONT(0.50) WITHIN GROUP (ORDER BY gmv_l12m) AS c2,
         PERCENTILE_CONT(0.75) WITHIN GROUP (ORDER BY gmv_l12m) AS c3
  FROM peers),
banded AS (
  SELECT s.*, (IFF(s.gmv_l12m >= k.c1, 1, 0) + IFF(s.gmv_l12m >= k.c2, 1, 0) + IFF(s.gmv_l12m >= k.c3, 1, 0)) AS gmv_band
  FROM bstat s CROSS JOIN cuts k),
band AS (
  SELECT gmv_band, COUNT(*) AS n_peers, MEDIAN(interval_days) AS band_interval_days,
         MEDIAN(size_cases / dmd_wk) AS band_size_to_demand
  FROM banded WHERE is_cadence AND dmd_wk > 0 GROUP BY 1),
plan AS (   -- one repeating schedule per brand (start date, gap, size) + type 3's first shipment
  SELECT s.brand_token, s.gmv_band, s.dmd_wk, s.gmv_l12m, s.block_wi, s.target_cases,
         CASE WHEN NOT s.is_live THEN 'TYPE3_ACTIVATION' WHEN s.is_cadence THEN 'TYPE1_CADENCE' ELSE 'TYPE2_PEER' END AS replen_method,
         IFF(s.is_cadence, s.size_cases, s.dmd_wk * bd.band_size_to_demand)
           * IFF(NOT s.is_live AND s.block_wi < 0, c.t3_hit_rate, 1)                          AS event_cases,
         IFF(s.is_cadence, s.interval_days, bd.band_interval_days)                            AS interval_days,
         DATEADD(week, c.earliest_wi, c.first_wk)                                             AS earliest,
         IFF(s.block_wi >= 0, DATEADD(week, s.block_wi, c.first_wk), NULL)                    AS block_wk,
         -- type 3 without a booking: first shipment at go-live + slip
         IFF(NOT s.is_live AND s.block_wi < 0 AND s.golive_wk <= DATEADD(week, 14, c.first_wk),
             GREATEST(DATEADD(week, c.earliest_wi, c.first_wk), DATEADD(week, c.t3_slip_weeks, s.golive_wk)), NULL) AS t3_first,
         s.target_cases * c.t3_adherence * c.t3_hit_rate                                      AS t3_first_cases,
         s.cad_last_wk, s.ever_last_wk, s.is_live
  FROM banded s
  CROSS JOIN cfg c
  LEFT JOIN band bd ON bd.gmv_band = s.gmv_band),
plan2 AS (
  SELECT p.*,
         CASE WHEN p.block_wk IS NOT NULL THEN DATEADD(hour, ROUND(p.interval_days * 24), p.block_wk)
              WHEN p.replen_method = 'TYPE1_CADENCE' THEN DATEADD(hour, ROUND(p.interval_days * 24), p.cad_last_wk)
              WHEN p.replen_method = 'TYPE2_PEER' AND p.ever_last_wk IS NOT NULL
                THEN DATEADD(hour, ROUND(p.interval_days * 24), p.ever_last_wk)
              WHEN p.replen_method = 'TYPE2_PEER' THEN p.earliest
              WHEN p.t3_first IS NOT NULL THEN DATEADD(hour, ROUND(p.interval_days * 24), p.t3_first)
         END AS next_raw
  FROM plan p),
shipments AS (
  SELECT p.brand_token,
         DATE_TRUNC('week', DATEADD(hour, ROUND(k.k * p.interval_days * 24), GREATEST(p.next_raw, p.earliest)))::DATE AS wk,
         p.event_cases AS cases
  FROM plan2 p CROSS JOIN kk k
  WHERE p.next_raw IS NOT NULL AND p.event_cases > 0 AND p.interval_days > 0
  UNION ALL
  SELECT brand_token, DATE_TRUNC('week', t3_first)::DATE, t3_first_cases
  FROM plan WHERE t3_first IS NOT NULL AND t3_first_cases > 0),
fc_ship AS (
  SELECT s.brand_token, w.wi, SUM(s.cases) * MAX(c.uplift) AS forecast_cases
  FROM shipments s JOIN wk w ON w.wk = s.wk CROSS JOIN cfg c
  GROUP BY 1, 2),
inb AS (
  SELECT b.brand_token, w.wi,
         COALESCE(r.booked_cases, 0)  AS booked_cases,
         COALESCE(r.overdue_cases, 0) AS overdue_cases,
         IFF(w.wi <= COALESCE(bl.block_wi, -1), 0, COALESCE(f.forecast_cases, 0)) AS forecast_cases
  FROM brand b CROSS JOIN wk w
  LEFT JOIN wro_bw r ON r.brand_token = b.brand_token AND r.wi = w.wi
  LEFT JOIN block bl ON bl.brand_token = b.brand_token
  LEFT JOIN fc_ship f ON f.brand_token = b.brand_token AND f.wi = w.wi),
act_wk AS (   -- not-live brand's activation week = its first week with any inbound
  SELECT i.brand_token, MIN(w.wk) AS activation_wk
  FROM inb i JOIN wk w ON w.wi = i.wi JOIN brand b ON b.brand_token = i.brand_token
  WHERE NOT b.is_live AND i.booked_cases + i.overdue_cases + i.forecast_cases > 0
  GROUP BY 1)

SELECT
  b.brand_token || '-' || TO_CHAR(w.wk, 'YYYY-MM-DD') AS id,   -- brand x forecast week
  c.asof                                        AS forecast_version,
  b.brand_token, b.brand_name, b.is_live, b.golive, b.golive_wk, b.golive_basis,
  w.wi, w.wk                                    AS forecast_week,
  ROUND(bw.demand_gmv, 2)                       AS demand_gmv,
  bw.demand_cases,
  COALESCE(p.target_cases, t.target_cases, 0)   AS target_cases,
  IFF(b.is_live, COALESCE(t.start_cases, 0), 0) AS start_cases,
  p.replen_method,
  i.booked_cases, i.overdue_cases, i.forecast_cases,
  i.booked_cases + i.overdue_cases + i.forecast_cases AS inbound_cases,   -- before the engine's stock gate
  aw.activation_wk,
  p.event_cases, p.interval_days, p2.next_raw AS next_shipment_at, p.t3_first, p.block_wi,
  p.gmv_band, p.gmv_l12m, p.dmd_wk
FROM brand b
CROSS JOIN cfg c
JOIN wk w ON TRUE
LEFT JOIN bw ON bw.brand_token = b.brand_token AND bw.wi = w.wi
LEFT JOIN brand_target t ON t.brand_token = b.brand_token
LEFT JOIN plan p ON p.brand_token = b.brand_token
LEFT JOIN plan2 p2 ON p2.brand_token = b.brand_token
LEFT JOIN inb i ON i.brand_token = b.brand_token AND i.wi = w.wi
LEFT JOIN act_wk aw ON aw.brand_token = b.brand_token
