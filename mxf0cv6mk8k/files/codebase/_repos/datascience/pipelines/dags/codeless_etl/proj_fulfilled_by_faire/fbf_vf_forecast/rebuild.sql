-- owner: somsakul.somboon@faire.com
-- owning_department: Strategy and Analytics R&D
-- owning_pillar: Value
-- owning_pod: Fulfillment
-- schedule: 0 15 * * 1
-- dag_args: {"start_date": datetime(2026, 11, 9, 0), "catchup": False, "max_active_runs": 1}
-- alert_slack_channels: #fbf-fs-data-alerts
-- deadline_hours: 6
-- dependency: ext:codeless_proj_fulfilled_by_faire_fbf_vf_brand_week_inputs.final {"succeed_on_future": True, "max_default_timeout_seconds": 8 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- dependency: ext:codeless_proj_fulfilled_by_faire_fbf_vf_sku_week_inputs.final {"succeed_on_future": True, "max_default_timeout_seconds": 8 * 60 * 60, "default_timeout_fraction_of_dag_data_interval_duration": 1}
-- Runs weekly on Mondays after both inputs tables
--
-- FbF Volume Forecast (non-labor) - engine, reading fbf_vf_brand_week_inputs and fbf_vf_sku_week_inputs.
-- The recursive member cannot reference its own computed columns, so inbound / outbound / backlog are
-- written out inline; the SKU roll is unrolled week by week because it needs brand-level window sums.
-- Reads the brand x week inputs and rolls each brand forward week by week:
--   inbound  = booked + overdue WROs + forecast shipments, the forecast part 0 when prior position >= target
--   gated (week < go-live week): no outbound, no backlog
--   brand outbound / backlog / position (brand totals) only drive the at-or-above-target gate.
-- Reported OUTBOUND is SKU level (fbf_vf_sku_week_inputs, backtested 11/12/26: full-horizon error 12% vs 19.5%
-- at brand level): each week the brand's forecast shipment is split across its listed SKUs by gap to target,
-- booked / overdue WRO lines land on their own SKU, and per SKU
--   outbound = MIN(demand + backlog, prior stock + inbound), floored at 0, nothing before go-live
--   backlog  = MAX(0, backlog + demand - outbound)
--   stock    = prior stock + inbound - outbound
-- Output grain and flow names match proj_fulfilled_by_faire.fbf_volume_forecast_locked:
--   OUTBOUND daily Mon-Fri (weekly x day mix), INBOUND_* weekly Monday-dated.
--   INBOUND_ACTIVATION = a not-live brand's inbound in its activation week = first week with inbound (source ACTIVATION).
--   Unknown go-lives are capacity placeholder brands in the inputs (golive_basis CAPACITY_PLACEHOLDER, brand_token
--   'PH-<go-live week>'); they replace the old flat ACTIVATION_FLOOR and get inbound AND outbound like known brands.
WITH RECURSIVE
cfg AS (
  SELECT 0.29 AS mix_mon, 0.24 AS mix_tue, 0.18 AS mix_wed, 0.15 AS mix_thu, 0.14 AS mix_fri
),
base AS (SELECT * FROM analytics.proj_fulfilled_by_faire.fbf_vf_brand_week_inputs),
sku_base AS (SELECT * FROM analytics.proj_fulfilled_by_faire.fbf_vf_sku_week_inputs),
eng (brand_token, wi, inb, outb, bl, pos) AS (
  -- seed row before week 0: position = start, no backlog
  SELECT brand_token, -1, 0::FLOAT, 0::FLOAT, 0::FLOAT, start_cases::FLOAT FROM base WHERE wi = 0
  UNION ALL
  SELECT b.brand_token, b.wi,
         (b.booked_cases + b.overdue_cases + IFF(e.pos >= b.target_cases, 0, b.forecast_cases)),
         IFF(b.forecast_week < b.golive_wk, 0, GREATEST(0, LEAST(b.demand_cases + e.bl, e.pos + (b.booked_cases + b.overdue_cases + IFF(e.pos >= b.target_cases, 0, b.forecast_cases))))),
         IFF(b.forecast_week < b.golive_wk, 0, GREATEST(0, e.bl + b.demand_cases - IFF(b.forecast_week < b.golive_wk, 0, GREATEST(0, LEAST(b.demand_cases + e.bl, e.pos + (b.booked_cases + b.overdue_cases + IFF(e.pos >= b.target_cases, 0, b.forecast_cases))))))),
         e.pos + (b.booked_cases + b.overdue_cases + IFF(e.pos >= b.target_cases, 0, b.forecast_cases)) - IFF(b.forecast_week < b.golive_wk, 0, GREATEST(0, LEAST(b.demand_cases + e.bl, e.pos + (b.booked_cases + b.overdue_cases + IFF(e.pos >= b.target_cases, 0, b.forecast_cases)))))
  FROM eng e
  JOIN base b ON b.brand_token = e.brand_token AND b.wi = e.wi + 1
),
brand AS (
  SELECT DISTINCT forecast_version, brand_token, brand_name, is_live, golive, golive_wk, golive_basis, replen_method, activation_wk
  FROM base
),
wk AS (SELECT DISTINCT wi, forecast_week AS wk FROM base),
brand_ship AS (   -- brand forecast shipment after the gate = engine inbound minus booked and overdue
  SELECT e.brand_token, e.wi, GREATEST(0, e.inb - b.booked_cases - b.overdue_cases) AS ship
  FROM eng e JOIN base b ON b.brand_token = e.brand_token AND b.wi = e.wi
),
sku_s0 AS (SELECT product_option_token, brand_token, target_cases, start_cases::FLOAT AS pos, 0::FLOAT AS bl
           FROM sku_base WHERE wi = 0),
sku_w0 AS (
  SELECT q.*, IFF(q.open_, GREATEST(0, q.bl0 + q.demand_cases - q.outb), 0) AS bl, q.pos0 + q.inb - q.outb AS pos
  FROM (
    SELECT p.*, IFF(p.open_, GREATEST(0, LEAST(p.demand_cases + p.bl0, p.pos0 + p.inb)), 0) AS outb
    FROM (
      SELECT a.*, a.wro_inb + a.ship * CASE WHEN a.gap_b > 0 THEN a.gap / a.gap_b
                                            WHEN a.dem_b > 0 THEN a.demand_cases / a.dem_b
                                            ELSE 1.0 / a.n_b END AS inb
      FROM (
        SELECT pr.product_option_token, pr.brand_token, pr.target_cases, pr.pos AS pos0, pr.bl AS bl0, 0 AS wi,
               sb.demand_cases, sb.booked_cases + sb.overdue_cases AS wro_inb, COALESCE(bs.ship, 0) AS ship,
               GREATEST(0, pr.target_cases - pr.pos) AS gap,
               SUM(GREATEST(0, pr.target_cases - pr.pos)) OVER (PARTITION BY pr.brand_token) AS gap_b,
               SUM(sb.demand_cases) OVER (PARTITION BY pr.brand_token) AS dem_b,
               COUNT(*) OVER (PARTITION BY pr.brand_token) AS n_b,
               (br.is_live OR sb.forecast_week >= br.golive_wk) AS open_
        FROM sku_s0 pr
        JOIN sku_base sb ON sb.product_option_token = pr.product_option_token AND sb.wi = 0
        JOIN brand br ON br.brand_token = pr.brand_token
        LEFT JOIN brand_ship bs ON bs.brand_token = pr.brand_token AND bs.wi = 0
      ) a
    ) p
  ) q
),
sku_w1 AS (
  SELECT q.*, IFF(q.open_, GREATEST(0, q.bl0 + q.demand_cases - q.outb), 0) AS bl, q.pos0 + q.inb - q.outb AS pos
  FROM (
    SELECT p.*, IFF(p.open_, GREATEST(0, LEAST(p.demand_cases + p.bl0, p.pos0 + p.inb)), 0) AS outb
    FROM (
      SELECT a.*, a.wro_inb + a.ship * CASE WHEN a.gap_b > 0 THEN a.gap / a.gap_b
                                            WHEN a.dem_b > 0 THEN a.demand_cases / a.dem_b
                                            ELSE 1.0 / a.n_b END AS inb
      FROM (
        SELECT pr.product_option_token, pr.brand_token, pr.target_cases, pr.pos AS pos0, pr.bl AS bl0, 1 AS wi,
               sb.demand_cases, sb.booked_cases + sb.overdue_cases AS wro_inb, COALESCE(bs.ship, 0) AS ship,
               GREATEST(0, pr.target_cases - pr.pos) AS gap,
               SUM(GREATEST(0, pr.target_cases - pr.pos)) OVER (PARTITION BY pr.brand_token) AS gap_b,
               SUM(sb.demand_cases) OVER (PARTITION BY pr.brand_token) AS dem_b,
               COUNT(*) OVER (PARTITION BY pr.brand_token) AS n_b,
               (br.is_live OR sb.forecast_week >= br.golive_wk) AS open_
        FROM sku_w0 pr
        JOIN sku_base sb ON sb.product_option_token = pr.product_option_token AND sb.wi = 1
        JOIN brand br ON br.brand_token = pr.brand_token
        LEFT JOIN brand_ship bs ON bs.brand_token = pr.brand_token AND bs.wi = 1
      ) a
    ) p
  ) q
),
sku_w2 AS (
  SELECT q.*, IFF(q.open_, GREATEST(0, q.bl0 + q.demand_cases - q.outb), 0) AS bl, q.pos0 + q.inb - q.outb AS pos
  FROM (
    SELECT p.*, IFF(p.open_, GREATEST(0, LEAST(p.demand_cases + p.bl0, p.pos0 + p.inb)), 0) AS outb
    FROM (
      SELECT a.*, a.wro_inb + a.ship * CASE WHEN a.gap_b > 0 THEN a.gap / a.gap_b
                                            WHEN a.dem_b > 0 THEN a.demand_cases / a.dem_b
                                            ELSE 1.0 / a.n_b END AS inb
      FROM (
        SELECT pr.product_option_token, pr.brand_token, pr.target_cases, pr.pos AS pos0, pr.bl AS bl0, 2 AS wi,
               sb.demand_cases, sb.booked_cases + sb.overdue_cases AS wro_inb, COALESCE(bs.ship, 0) AS ship,
               GREATEST(0, pr.target_cases - pr.pos) AS gap,
               SUM(GREATEST(0, pr.target_cases - pr.pos)) OVER (PARTITION BY pr.brand_token) AS gap_b,
               SUM(sb.demand_cases) OVER (PARTITION BY pr.brand_token) AS dem_b,
               COUNT(*) OVER (PARTITION BY pr.brand_token) AS n_b,
               (br.is_live OR sb.forecast_week >= br.golive_wk) AS open_
        FROM sku_w1 pr
        JOIN sku_base sb ON sb.product_option_token = pr.product_option_token AND sb.wi = 2
        JOIN brand br ON br.brand_token = pr.brand_token
        LEFT JOIN brand_ship bs ON bs.brand_token = pr.brand_token AND bs.wi = 2
      ) a
    ) p
  ) q
),
sku_w3 AS (
  SELECT q.*, IFF(q.open_, GREATEST(0, q.bl0 + q.demand_cases - q.outb), 0) AS bl, q.pos0 + q.inb - q.outb AS pos
  FROM (
    SELECT p.*, IFF(p.open_, GREATEST(0, LEAST(p.demand_cases + p.bl0, p.pos0 + p.inb)), 0) AS outb
    FROM (
      SELECT a.*, a.wro_inb + a.ship * CASE WHEN a.gap_b > 0 THEN a.gap / a.gap_b
                                            WHEN a.dem_b > 0 THEN a.demand_cases / a.dem_b
                                            ELSE 1.0 / a.n_b END AS inb
      FROM (
        SELECT pr.product_option_token, pr.brand_token, pr.target_cases, pr.pos AS pos0, pr.bl AS bl0, 3 AS wi,
               sb.demand_cases, sb.booked_cases + sb.overdue_cases AS wro_inb, COALESCE(bs.ship, 0) AS ship,
               GREATEST(0, pr.target_cases - pr.pos) AS gap,
               SUM(GREATEST(0, pr.target_cases - pr.pos)) OVER (PARTITION BY pr.brand_token) AS gap_b,
               SUM(sb.demand_cases) OVER (PARTITION BY pr.brand_token) AS dem_b,
               COUNT(*) OVER (PARTITION BY pr.brand_token) AS n_b,
               (br.is_live OR sb.forecast_week >= br.golive_wk) AS open_
        FROM sku_w2 pr
        JOIN sku_base sb ON sb.product_option_token = pr.product_option_token AND sb.wi = 3
        JOIN brand br ON br.brand_token = pr.brand_token
        LEFT JOIN brand_ship bs ON bs.brand_token = pr.brand_token AND bs.wi = 3
      ) a
    ) p
  ) q
),
sku_w4 AS (
  SELECT q.*, IFF(q.open_, GREATEST(0, q.bl0 + q.demand_cases - q.outb), 0) AS bl, q.pos0 + q.inb - q.outb AS pos
  FROM (
    SELECT p.*, IFF(p.open_, GREATEST(0, LEAST(p.demand_cases + p.bl0, p.pos0 + p.inb)), 0) AS outb
    FROM (
      SELECT a.*, a.wro_inb + a.ship * CASE WHEN a.gap_b > 0 THEN a.gap / a.gap_b
                                            WHEN a.dem_b > 0 THEN a.demand_cases / a.dem_b
                                            ELSE 1.0 / a.n_b END AS inb
      FROM (
        SELECT pr.product_option_token, pr.brand_token, pr.target_cases, pr.pos AS pos0, pr.bl AS bl0, 4 AS wi,
               sb.demand_cases, sb.booked_cases + sb.overdue_cases AS wro_inb, COALESCE(bs.ship, 0) AS ship,
               GREATEST(0, pr.target_cases - pr.pos) AS gap,
               SUM(GREATEST(0, pr.target_cases - pr.pos)) OVER (PARTITION BY pr.brand_token) AS gap_b,
               SUM(sb.demand_cases) OVER (PARTITION BY pr.brand_token) AS dem_b,
               COUNT(*) OVER (PARTITION BY pr.brand_token) AS n_b,
               (br.is_live OR sb.forecast_week >= br.golive_wk) AS open_
        FROM sku_w3 pr
        JOIN sku_base sb ON sb.product_option_token = pr.product_option_token AND sb.wi = 4
        JOIN brand br ON br.brand_token = pr.brand_token
        LEFT JOIN brand_ship bs ON bs.brand_token = pr.brand_token AND bs.wi = 4
      ) a
    ) p
  ) q
),
sku_w5 AS (
  SELECT q.*, IFF(q.open_, GREATEST(0, q.bl0 + q.demand_cases - q.outb), 0) AS bl, q.pos0 + q.inb - q.outb AS pos
  FROM (
    SELECT p.*, IFF(p.open_, GREATEST(0, LEAST(p.demand_cases + p.bl0, p.pos0 + p.inb)), 0) AS outb
    FROM (
      SELECT a.*, a.wro_inb + a.ship * CASE WHEN a.gap_b > 0 THEN a.gap / a.gap_b
                                            WHEN a.dem_b > 0 THEN a.demand_cases / a.dem_b
                                            ELSE 1.0 / a.n_b END AS inb
      FROM (
        SELECT pr.product_option_token, pr.brand_token, pr.target_cases, pr.pos AS pos0, pr.bl AS bl0, 5 AS wi,
               sb.demand_cases, sb.booked_cases + sb.overdue_cases AS wro_inb, COALESCE(bs.ship, 0) AS ship,
               GREATEST(0, pr.target_cases - pr.pos) AS gap,
               SUM(GREATEST(0, pr.target_cases - pr.pos)) OVER (PARTITION BY pr.brand_token) AS gap_b,
               SUM(sb.demand_cases) OVER (PARTITION BY pr.brand_token) AS dem_b,
               COUNT(*) OVER (PARTITION BY pr.brand_token) AS n_b,
               (br.is_live OR sb.forecast_week >= br.golive_wk) AS open_
        FROM sku_w4 pr
        JOIN sku_base sb ON sb.product_option_token = pr.product_option_token AND sb.wi = 5
        JOIN brand br ON br.brand_token = pr.brand_token
        LEFT JOIN brand_ship bs ON bs.brand_token = pr.brand_token AND bs.wi = 5
      ) a
    ) p
  ) q
),
sku_w6 AS (
  SELECT q.*, IFF(q.open_, GREATEST(0, q.bl0 + q.demand_cases - q.outb), 0) AS bl, q.pos0 + q.inb - q.outb AS pos
  FROM (
    SELECT p.*, IFF(p.open_, GREATEST(0, LEAST(p.demand_cases + p.bl0, p.pos0 + p.inb)), 0) AS outb
    FROM (
      SELECT a.*, a.wro_inb + a.ship * CASE WHEN a.gap_b > 0 THEN a.gap / a.gap_b
                                            WHEN a.dem_b > 0 THEN a.demand_cases / a.dem_b
                                            ELSE 1.0 / a.n_b END AS inb
      FROM (
        SELECT pr.product_option_token, pr.brand_token, pr.target_cases, pr.pos AS pos0, pr.bl AS bl0, 6 AS wi,
               sb.demand_cases, sb.booked_cases + sb.overdue_cases AS wro_inb, COALESCE(bs.ship, 0) AS ship,
               GREATEST(0, pr.target_cases - pr.pos) AS gap,
               SUM(GREATEST(0, pr.target_cases - pr.pos)) OVER (PARTITION BY pr.brand_token) AS gap_b,
               SUM(sb.demand_cases) OVER (PARTITION BY pr.brand_token) AS dem_b,
               COUNT(*) OVER (PARTITION BY pr.brand_token) AS n_b,
               (br.is_live OR sb.forecast_week >= br.golive_wk) AS open_
        FROM sku_w5 pr
        JOIN sku_base sb ON sb.product_option_token = pr.product_option_token AND sb.wi = 6
        JOIN brand br ON br.brand_token = pr.brand_token
        LEFT JOIN brand_ship bs ON bs.brand_token = pr.brand_token AND bs.wi = 6
      ) a
    ) p
  ) q
),
sku_w7 AS (
  SELECT q.*, IFF(q.open_, GREATEST(0, q.bl0 + q.demand_cases - q.outb), 0) AS bl, q.pos0 + q.inb - q.outb AS pos
  FROM (
    SELECT p.*, IFF(p.open_, GREATEST(0, LEAST(p.demand_cases + p.bl0, p.pos0 + p.inb)), 0) AS outb
    FROM (
      SELECT a.*, a.wro_inb + a.ship * CASE WHEN a.gap_b > 0 THEN a.gap / a.gap_b
                                            WHEN a.dem_b > 0 THEN a.demand_cases / a.dem_b
                                            ELSE 1.0 / a.n_b END AS inb
      FROM (
        SELECT pr.product_option_token, pr.brand_token, pr.target_cases, pr.pos AS pos0, pr.bl AS bl0, 7 AS wi,
               sb.demand_cases, sb.booked_cases + sb.overdue_cases AS wro_inb, COALESCE(bs.ship, 0) AS ship,
               GREATEST(0, pr.target_cases - pr.pos) AS gap,
               SUM(GREATEST(0, pr.target_cases - pr.pos)) OVER (PARTITION BY pr.brand_token) AS gap_b,
               SUM(sb.demand_cases) OVER (PARTITION BY pr.brand_token) AS dem_b,
               COUNT(*) OVER (PARTITION BY pr.brand_token) AS n_b,
               (br.is_live OR sb.forecast_week >= br.golive_wk) AS open_
        FROM sku_w6 pr
        JOIN sku_base sb ON sb.product_option_token = pr.product_option_token AND sb.wi = 7
        JOIN brand br ON br.brand_token = pr.brand_token
        LEFT JOIN brand_ship bs ON bs.brand_token = pr.brand_token AND bs.wi = 7
      ) a
    ) p
  ) q
),
sku_w8 AS (
  SELECT q.*, IFF(q.open_, GREATEST(0, q.bl0 + q.demand_cases - q.outb), 0) AS bl, q.pos0 + q.inb - q.outb AS pos
  FROM (
    SELECT p.*, IFF(p.open_, GREATEST(0, LEAST(p.demand_cases + p.bl0, p.pos0 + p.inb)), 0) AS outb
    FROM (
      SELECT a.*, a.wro_inb + a.ship * CASE WHEN a.gap_b > 0 THEN a.gap / a.gap_b
                                            WHEN a.dem_b > 0 THEN a.demand_cases / a.dem_b
                                            ELSE 1.0 / a.n_b END AS inb
      FROM (
        SELECT pr.product_option_token, pr.brand_token, pr.target_cases, pr.pos AS pos0, pr.bl AS bl0, 8 AS wi,
               sb.demand_cases, sb.booked_cases + sb.overdue_cases AS wro_inb, COALESCE(bs.ship, 0) AS ship,
               GREATEST(0, pr.target_cases - pr.pos) AS gap,
               SUM(GREATEST(0, pr.target_cases - pr.pos)) OVER (PARTITION BY pr.brand_token) AS gap_b,
               SUM(sb.demand_cases) OVER (PARTITION BY pr.brand_token) AS dem_b,
               COUNT(*) OVER (PARTITION BY pr.brand_token) AS n_b,
               (br.is_live OR sb.forecast_week >= br.golive_wk) AS open_
        FROM sku_w7 pr
        JOIN sku_base sb ON sb.product_option_token = pr.product_option_token AND sb.wi = 8
        JOIN brand br ON br.brand_token = pr.brand_token
        LEFT JOIN brand_ship bs ON bs.brand_token = pr.brand_token AND bs.wi = 8
      ) a
    ) p
  ) q
),
sku_w9 AS (
  SELECT q.*, IFF(q.open_, GREATEST(0, q.bl0 + q.demand_cases - q.outb), 0) AS bl, q.pos0 + q.inb - q.outb AS pos
  FROM (
    SELECT p.*, IFF(p.open_, GREATEST(0, LEAST(p.demand_cases + p.bl0, p.pos0 + p.inb)), 0) AS outb
    FROM (
      SELECT a.*, a.wro_inb + a.ship * CASE WHEN a.gap_b > 0 THEN a.gap / a.gap_b
                                            WHEN a.dem_b > 0 THEN a.demand_cases / a.dem_b
                                            ELSE 1.0 / a.n_b END AS inb
      FROM (
        SELECT pr.product_option_token, pr.brand_token, pr.target_cases, pr.pos AS pos0, pr.bl AS bl0, 9 AS wi,
               sb.demand_cases, sb.booked_cases + sb.overdue_cases AS wro_inb, COALESCE(bs.ship, 0) AS ship,
               GREATEST(0, pr.target_cases - pr.pos) AS gap,
               SUM(GREATEST(0, pr.target_cases - pr.pos)) OVER (PARTITION BY pr.brand_token) AS gap_b,
               SUM(sb.demand_cases) OVER (PARTITION BY pr.brand_token) AS dem_b,
               COUNT(*) OVER (PARTITION BY pr.brand_token) AS n_b,
               (br.is_live OR sb.forecast_week >= br.golive_wk) AS open_
        FROM sku_w8 pr
        JOIN sku_base sb ON sb.product_option_token = pr.product_option_token AND sb.wi = 9
        JOIN brand br ON br.brand_token = pr.brand_token
        LEFT JOIN brand_ship bs ON bs.brand_token = pr.brand_token AND bs.wi = 9
      ) a
    ) p
  ) q
),
sku_w10 AS (
  SELECT q.*, IFF(q.open_, GREATEST(0, q.bl0 + q.demand_cases - q.outb), 0) AS bl, q.pos0 + q.inb - q.outb AS pos
  FROM (
    SELECT p.*, IFF(p.open_, GREATEST(0, LEAST(p.demand_cases + p.bl0, p.pos0 + p.inb)), 0) AS outb
    FROM (
      SELECT a.*, a.wro_inb + a.ship * CASE WHEN a.gap_b > 0 THEN a.gap / a.gap_b
                                            WHEN a.dem_b > 0 THEN a.demand_cases / a.dem_b
                                            ELSE 1.0 / a.n_b END AS inb
      FROM (
        SELECT pr.product_option_token, pr.brand_token, pr.target_cases, pr.pos AS pos0, pr.bl AS bl0, 10 AS wi,
               sb.demand_cases, sb.booked_cases + sb.overdue_cases AS wro_inb, COALESCE(bs.ship, 0) AS ship,
               GREATEST(0, pr.target_cases - pr.pos) AS gap,
               SUM(GREATEST(0, pr.target_cases - pr.pos)) OVER (PARTITION BY pr.brand_token) AS gap_b,
               SUM(sb.demand_cases) OVER (PARTITION BY pr.brand_token) AS dem_b,
               COUNT(*) OVER (PARTITION BY pr.brand_token) AS n_b,
               (br.is_live OR sb.forecast_week >= br.golive_wk) AS open_
        FROM sku_w9 pr
        JOIN sku_base sb ON sb.product_option_token = pr.product_option_token AND sb.wi = 10
        JOIN brand br ON br.brand_token = pr.brand_token
        LEFT JOIN brand_ship bs ON bs.brand_token = pr.brand_token AND bs.wi = 10
      ) a
    ) p
  ) q
),
sku_w11 AS (
  SELECT q.*, IFF(q.open_, GREATEST(0, q.bl0 + q.demand_cases - q.outb), 0) AS bl, q.pos0 + q.inb - q.outb AS pos
  FROM (
    SELECT p.*, IFF(p.open_, GREATEST(0, LEAST(p.demand_cases + p.bl0, p.pos0 + p.inb)), 0) AS outb
    FROM (
      SELECT a.*, a.wro_inb + a.ship * CASE WHEN a.gap_b > 0 THEN a.gap / a.gap_b
                                            WHEN a.dem_b > 0 THEN a.demand_cases / a.dem_b
                                            ELSE 1.0 / a.n_b END AS inb
      FROM (
        SELECT pr.product_option_token, pr.brand_token, pr.target_cases, pr.pos AS pos0, pr.bl AS bl0, 11 AS wi,
               sb.demand_cases, sb.booked_cases + sb.overdue_cases AS wro_inb, COALESCE(bs.ship, 0) AS ship,
               GREATEST(0, pr.target_cases - pr.pos) AS gap,
               SUM(GREATEST(0, pr.target_cases - pr.pos)) OVER (PARTITION BY pr.brand_token) AS gap_b,
               SUM(sb.demand_cases) OVER (PARTITION BY pr.brand_token) AS dem_b,
               COUNT(*) OVER (PARTITION BY pr.brand_token) AS n_b,
               (br.is_live OR sb.forecast_week >= br.golive_wk) AS open_
        FROM sku_w10 pr
        JOIN sku_base sb ON sb.product_option_token = pr.product_option_token AND sb.wi = 11
        JOIN brand br ON br.brand_token = pr.brand_token
        LEFT JOIN brand_ship bs ON bs.brand_token = pr.brand_token AND bs.wi = 11
      ) a
    ) p
  ) q
),
sku_w12 AS (
  SELECT q.*, IFF(q.open_, GREATEST(0, q.bl0 + q.demand_cases - q.outb), 0) AS bl, q.pos0 + q.inb - q.outb AS pos
  FROM (
    SELECT p.*, IFF(p.open_, GREATEST(0, LEAST(p.demand_cases + p.bl0, p.pos0 + p.inb)), 0) AS outb
    FROM (
      SELECT a.*, a.wro_inb + a.ship * CASE WHEN a.gap_b > 0 THEN a.gap / a.gap_b
                                            WHEN a.dem_b > 0 THEN a.demand_cases / a.dem_b
                                            ELSE 1.0 / a.n_b END AS inb
      FROM (
        SELECT pr.product_option_token, pr.brand_token, pr.target_cases, pr.pos AS pos0, pr.bl AS bl0, 12 AS wi,
               sb.demand_cases, sb.booked_cases + sb.overdue_cases AS wro_inb, COALESCE(bs.ship, 0) AS ship,
               GREATEST(0, pr.target_cases - pr.pos) AS gap,
               SUM(GREATEST(0, pr.target_cases - pr.pos)) OVER (PARTITION BY pr.brand_token) AS gap_b,
               SUM(sb.demand_cases) OVER (PARTITION BY pr.brand_token) AS dem_b,
               COUNT(*) OVER (PARTITION BY pr.brand_token) AS n_b,
               (br.is_live OR sb.forecast_week >= br.golive_wk) AS open_
        FROM sku_w11 pr
        JOIN sku_base sb ON sb.product_option_token = pr.product_option_token AND sb.wi = 12
        JOIN brand br ON br.brand_token = pr.brand_token
        LEFT JOIN brand_ship bs ON bs.brand_token = pr.brand_token AND bs.wi = 12
      ) a
    ) p
  ) q
),
sku_w13 AS (
  SELECT q.*, IFF(q.open_, GREATEST(0, q.bl0 + q.demand_cases - q.outb), 0) AS bl, q.pos0 + q.inb - q.outb AS pos
  FROM (
    SELECT p.*, IFF(p.open_, GREATEST(0, LEAST(p.demand_cases + p.bl0, p.pos0 + p.inb)), 0) AS outb
    FROM (
      SELECT a.*, a.wro_inb + a.ship * CASE WHEN a.gap_b > 0 THEN a.gap / a.gap_b
                                            WHEN a.dem_b > 0 THEN a.demand_cases / a.dem_b
                                            ELSE 1.0 / a.n_b END AS inb
      FROM (
        SELECT pr.product_option_token, pr.brand_token, pr.target_cases, pr.pos AS pos0, pr.bl AS bl0, 13 AS wi,
               sb.demand_cases, sb.booked_cases + sb.overdue_cases AS wro_inb, COALESCE(bs.ship, 0) AS ship,
               GREATEST(0, pr.target_cases - pr.pos) AS gap,
               SUM(GREATEST(0, pr.target_cases - pr.pos)) OVER (PARTITION BY pr.brand_token) AS gap_b,
               SUM(sb.demand_cases) OVER (PARTITION BY pr.brand_token) AS dem_b,
               COUNT(*) OVER (PARTITION BY pr.brand_token) AS n_b,
               (br.is_live OR sb.forecast_week >= br.golive_wk) AS open_
        FROM sku_w12 pr
        JOIN sku_base sb ON sb.product_option_token = pr.product_option_token AND sb.wi = 13
        JOIN brand br ON br.brand_token = pr.brand_token
        LEFT JOIN brand_ship bs ON bs.brand_token = pr.brand_token AND bs.wi = 13
      ) a
    ) p
  ) q
),
sku_w14 AS (
  SELECT q.*, IFF(q.open_, GREATEST(0, q.bl0 + q.demand_cases - q.outb), 0) AS bl, q.pos0 + q.inb - q.outb AS pos
  FROM (
    SELECT p.*, IFF(p.open_, GREATEST(0, LEAST(p.demand_cases + p.bl0, p.pos0 + p.inb)), 0) AS outb
    FROM (
      SELECT a.*, a.wro_inb + a.ship * CASE WHEN a.gap_b > 0 THEN a.gap / a.gap_b
                                            WHEN a.dem_b > 0 THEN a.demand_cases / a.dem_b
                                            ELSE 1.0 / a.n_b END AS inb
      FROM (
        SELECT pr.product_option_token, pr.brand_token, pr.target_cases, pr.pos AS pos0, pr.bl AS bl0, 14 AS wi,
               sb.demand_cases, sb.booked_cases + sb.overdue_cases AS wro_inb, COALESCE(bs.ship, 0) AS ship,
               GREATEST(0, pr.target_cases - pr.pos) AS gap,
               SUM(GREATEST(0, pr.target_cases - pr.pos)) OVER (PARTITION BY pr.brand_token) AS gap_b,
               SUM(sb.demand_cases) OVER (PARTITION BY pr.brand_token) AS dem_b,
               COUNT(*) OVER (PARTITION BY pr.brand_token) AS n_b,
               (br.is_live OR sb.forecast_week >= br.golive_wk) AS open_
        FROM sku_w13 pr
        JOIN sku_base sb ON sb.product_option_token = pr.product_option_token AND sb.wi = 14
        JOIN brand br ON br.brand_token = pr.brand_token
        LEFT JOIN brand_ship bs ON bs.brand_token = pr.brand_token AND bs.wi = 14
      ) a
    ) p
  ) q
),
sku_out AS (
  SELECT brand_token, wi, SUM(outb) AS outb FROM (
  SELECT brand_token, wi, outb FROM sku_w0
  UNION ALL SELECT brand_token, wi, outb FROM sku_w1
  UNION ALL SELECT brand_token, wi, outb FROM sku_w2
  UNION ALL SELECT brand_token, wi, outb FROM sku_w3
  UNION ALL SELECT brand_token, wi, outb FROM sku_w4
  UNION ALL SELECT brand_token, wi, outb FROM sku_w5
  UNION ALL SELECT brand_token, wi, outb FROM sku_w6
  UNION ALL SELECT brand_token, wi, outb FROM sku_w7
  UNION ALL SELECT brand_token, wi, outb FROM sku_w8
  UNION ALL SELECT brand_token, wi, outb FROM sku_w9
  UNION ALL SELECT brand_token, wi, outb FROM sku_w10
  UNION ALL SELECT brand_token, wi, outb FROM sku_w11
  UNION ALL SELECT brand_token, wi, outb FROM sku_w12
  UNION ALL SELECT brand_token, wi, outb FROM sku_w13
  UNION ALL SELECT brand_token, wi, outb FROM sku_w14
  ) GROUP BY 1, 2
),
inbound AS (
  SELECT br.forecast_version, br.brand_token, br.brand_name,
         IFF(NOT br.is_live AND w.wk = br.activation_wk, 'INBOUND_ACTIVATION', 'INBOUND_REPLEN') AS flow,
         IFF(NOT br.is_live AND w.wk = br.activation_wk, 'ACTIVATION', 'REPLEN')                AS source,
         br.replen_method, w.wk AS forecast_date, e.inb AS forecast_cases,
         br.is_live, br.golive, br.golive_basis
  FROM eng e JOIN brand br ON br.brand_token = e.brand_token JOIN wk w ON w.wi = e.wi
),
has_sku AS (SELECT DISTINCT brand_token FROM sku_base),
outbound AS (   -- SKU-level outbound; brands with no listed SKUs (capacity placeholders) use the brand roll
  SELECT br.forecast_version, br.brand_token, br.brand_name, 'OUTBOUND' AS flow,
         CASE WHEN br.is_live THEN 'DEMAND_FORECAST' WHEN br.golive_basis = 'CAPACITY_PLACEHOLDER' THEN 'PLACEHOLDER'
              ELSE 'FALLBACK' END AS source, br.replen_method,
         DATEADD(day, d.dow, w.wk) AS forecast_date,
         IFF(hs.brand_token IS NULL, e.outb, COALESCE(so.outb, 0))
           * CASE d.dow WHEN 0 THEN c.mix_mon WHEN 1 THEN c.mix_tue WHEN 2 THEN c.mix_wed
                        WHEN 3 THEN c.mix_thu ELSE c.mix_fri END AS forecast_cases,
         br.is_live, br.golive, br.golive_basis
  FROM eng e
  JOIN brand br ON br.brand_token = e.brand_token
  JOIN wk w ON w.wi = e.wi
  LEFT JOIN has_sku hs ON hs.brand_token = e.brand_token
  LEFT JOIN sku_out so ON so.brand_token = e.brand_token AND so.wi = e.wi
  CROSS JOIN (SELECT ROW_NUMBER() OVER (ORDER BY SEQ4()) - 1 AS dow FROM TABLE(GENERATOR(ROWCOUNT => 5))) d
  CROSS JOIN cfg c
)
SELECT COALESCE(brand_token, 'FLOOR') || '-' || flow || '-' || source || '-' || TO_CHAR(forecast_date, 'YYYY-MM-DD') AS id,
       forecast_version, brand_token, brand_name, flow, source, replen_method, forecast_date,
       forecast_cases, is_live AS is_live_at_run, golive AS activation_date, golive_basis
FROM (SELECT * FROM inbound UNION ALL SELECT * FROM outbound)
