# Impact Card — Retailer Low-Latency LTV Pipeline

> The primary in-scope downstream asset. Thin + pointer-based: the sections below
> are the **complete data contract** the pipeline depends on (so you know what a
> change could break), but you MUST read the linked code fresh each run for the
> live thresholds/windows — they change. The runbook is the operational source of
> truth; this card is the change-risk lens on top of it.

> **Minimal-checks philosophy (read before flagging).** This card is deliberately
> _complete as knowledge_ but _narrow as a trigger_. The skill scans **backend /
> frontend PRs and experiment ramps** — not DS-internal SQL. So only flag when such
> a change plausibly alters _when / whether_ one of the few **high-blast-radius
> upstream signals** below is populated (an identity/timing/event-logging/schema
> mechanism), not merely because a change touches something this pipeline reads.
> When in doubt, prefer **NONE + a one-line why** over a speculative flag. See
> "Minimal trigger surface" and "What NOT to flag".

## Ownership / notify

- **Owner / DRI:** `@daniel.gleason` (Retailer Growth DS, pod Retailer Acquisition).
  DRI is **fallback**, not the first ping.
- **Producer repo:** `Faire/datascience`.
- **Consumer:** Paid Marketing (`#pod-paid-marketing`) via the `etl_marketing.*`
  bidding tables (Google / FB / Bing / PII).
- **Who to tag for review (always, when this card matches):**
  1. **Primary reactor — current RG DS on-call.** Channel `#data-alerts-retailer-growth`.
     Resolve the person from PagerDuty schedule `PTMH80H` and @ them **in that
     channel**. Do **not** DM `@daniel.gleason` first.
  2. **DRI fallback:** `@daniel.gleason` — only if on-call is unavailable or the
     issue needs the LTV owner.
- **Also notify:** model-quality follow-up `#data-alerts-retailer-ltv-modeling`;
  escalation stakeholder `#pod-paid-marketing`.
- **On-call is tagged on every HIGH/MEDIUM.** This card _is_ the downstream
  consumer, so RG DS on-call is tagged even when the trigger is an upstream
  table (then also tag that table's owner, per its card).
- **Faire Review cannot post to Slack** (no Slack MCP in the review orchestrator).
  The GitHub comment must tell the **author** to paste HIGH/MEDIUM into
  `#data-alerts-retailer-growth` and @ the current on-call. Never claim a Slack
  message was sent.

## Authoritative knowledge + latest code (READ THESE — they change)

- **Full runbook (start here):**
  `datascience/.agents/personal/retailer_growth_oncall/knowledge/retailer_ltv_low_latency.md`
  (all 4 DAGs, upstream deps, fallback constants, failure modes, diagnostics).
- **Branch A readiness SQL (engagement/signup — the incident choke point):**
  `datascience/airflow/dags/retailer_ltv/sql/pecan_guava_hourly_feature_stats_append.sql`
  — computes `perc_has_engagement`, `perc_has_24h_engagement`, the feature averages,
  and the `pecan_ready` / `guava_ready` flags.
- **Branch B readiness SQL (pGMV — post first-confirmed-order):**
  `datascience/airflow/dags/retailer_ltv/sql/pgmv_hourly_feature_stats_append.sql`
  — computes `perc_has_fcos/fcob`, `perc_has_rrf`, annual-sales / order-content / KG
  aggregates, and `pGMV_ready`.
- **Predict DAG + branch/sensor logic:**
  `datascience/airflow/dags/retailer_ltv/retailer_ltv_low_latency_predict_dag.py`
  (`branch_pecan_guava_logic`, `branch_pgmv_logic`, the two Google-attribution sensors,
  `alert_attribution_data_not_ready`).
- **Fallback DAG (freshness constants):**
  `datascience/airflow/dags/retailer_ltv/retailer_ltv_low_latency_fallback_dag.py`
  (`ALERT_LATENCY_HOURS`, `MAX_LATENCY_HOURS`; fallback reads only `canonical.retailers`).
- **Model feature SQL (window/semantics for the engagement join):**
  `datascience/apps/maker_leads/model_configs/retailer_time_series_model_config.py`
  (`engagement_features_1d`; `datediff(minute, created_at, started_at) <= 1440`).

## The pipeline in one paragraph

Runs **hourly**. Two **independent** readiness branches gate scoring:
**Branch A (engagement/signup)** keyed on `canonical.retailers.created_at` with a
**24h (F24H = 1440 min) window** feeds Pecan v3 paid/nonpaid + Guava v2;
**Branch B (pGMV)** keyed on `canonical.retailers.first_confirmed_order_at` feeds
pGMV v2. Each branch writes an hourly readiness row; the DAG only scores that branch
if its latest **ready** hour advances. If a branch stalls → predictions skip → the
`etl_marketing.*` bidding exports go stale → the calibrated **fallback** (which reads
**only `canonical.retailers`**) takes over at `MAX_LATENCY_HOURS` (40h). So a break
upstream degrades the _live_ signal, and if it also delays `canonical.retailers`, it
degrades the _fallback_ too.

## Complete data contract — per branch (read the SQL for the live gate list)

### Branch A — Pecan / Guava (engagement; key = `retailers.created_at`; F24H = 1440 min)

`pecan_ready` / `guava_ready` are big AND-chains. Today's gates, grouped by the
upstream signal each one is really testing (thresholds change — read the SQL):

- **Cohort / channel mix:** `n_retailers > 50`; `perc_usa_can > 0.1`,
  `perc_google > 0.1`, `perc_facebook > 0.02`.
  → source: `canonical.retailers` + `etl.retailer_attribution_details`
  (`signup_attribution_channel(_bucket)`).
- **Engagement (highest blast radius — the incident gate):**
  `perc_has_engagement > 0.9` — share of new retailers whose F24H visits are findable
  via `canonical.visits.user_retailer_id = canonical.retailers.id`; plus
  `perc_has_24h_engagement > 0` (24h maturity), `avg_num_visits > 1`,
  `avg_cart_adds > 0.5`, `avg_cart_views > 0.5`, `avg_duration_seconds > 500`.
  → source: `canonical.visits` (`user_retailer_id`, `num_events_by_action['cart:add'
|'cart:view']`, `started_at`/`ended_at`) joined to `canonical.retailers`.
- **OwF:** `avg_owf_applied_24h > 0.001`.
  → source: `production.retailer_launch_with_faire_details` / `_applications`
  (`applied_at`, `application_processed_at`, `status`), F24H.
- **RBV (brands visited):** `perc_has_rbv > 0.9`, `avg_brands_visited_active > 0.1`.
  → source: `production.retailer_brand_visits` (impression within 1D) ⋈
  `etl.brand_daily_stats.is_active`.
- **Guava adds (on top of Pecan):** `perc_has_foi > 0.5` & `perc_foi_created_24h > 0.5`
  (`production.offers` where `name like '%FIRST_ORDER%'`, first offer within 24h);
  `perc_has_cart > 0.05` & `avg_cart_value_usd_1d > 20`
  (`canonical.cart_items` added within 24h).
- KG features (`perc_kg_features`, `perc_ssr_rating`) are computed but currently
  **commented out** of the gate — informational, do not treat as a live gate.

### Branch B — pGMV (post-FCO; key = `canonical.retailers.first_confirmed_order_at`)

`pGMV_ready` gates (today; read the SQL):

- **FCO presence must be 100%:** `perc_has_fcos = 1` and `perc_has_fcob = 1`.
  → source: `canonical.brand_orders` where `ranks:is_retailer_first_confirmed = True`
  (the FCO flag) + `canonical.retailers.first_confirmed_order_at`. A mislabel or
  drop of the FCO flag empties this branch.
- **Order content:** `avg_first_confirmed_order_total_usd > 100`,
  `avg_first_order_session_brands_visited > 0`, `avg_first_order_distinct_brands >= 1`,
  `avg_first_order_on_net_terms > 0`.
  → source: `canonical.brand_orders`, `canonical.brand_order_payments`
  (`total_credits_redeemed_usd`, `payment_term`), `canonical.brand_order_shipping_v2`
  (`free_shipping_reason`), `production.retailer_brand_visits`.
- **Relationship features:** `perc_has_rrf > 0.9`.
  → source: `etl_datascience.retailer_relationship_features` (rebuilt in-DAG).
- **Annual sales:** `perc_retailers_with_annual_sales_max_dollars > 0.5`,
  `avg_annual_sales_max_dollars >= 50000`.
  → source: `production.retailers.annual_sales_max_dollars`.
- **KG scraped-URL coverage:** `perc_has_kg_scrapped_url > 0.5`.
  → source: `etl_knowledge_graph.features` + `production.retailers.url_domain`.
- **Channel mix:** `perc_usa_can > 0`, `perc_direct < 0.6`, `perc_google > 0`.

### Attribution & export (the last mile — Google)

- Export gates on **Google attribution freshness**: `canonical.visits.utm_params['gclid']`
  - `etl.retailer_attribution_details.marketing_signup_attributed_visit_id =
canonical.visits.id` + `signup_attribution_channel ilike '%google%'`. The predict
    DAG's two sensors compare this to the last exported partition; missing fresh
    gclid rows → `alert_attribution_data_not_ready` (PagerDuty).
- `signup_attribution_channel(_bucket)` decides **which** retailers each model scores
  and which get Google / FB / Bing exports — a silent reclassification changes
  export eligibility.

### Fallback freshness (why `canonical.retailers` timing is doubly critical)

- Fallback reads **only `canonical.retailers`** → **CR staleness == fallback staleness**.
  `ALERT_LATENCY_HOURS = 34` (PagerDuty) / `MAX_LATENCY_HOURS = 40` (flip to fallback).
  Anything that delays `canonical.retailers` landing hits _both_ the live path and the
  safety net.

## Minimal trigger surface — when to actually flag (keep FP low)

Flag **only** when a BE/FE change or XP ramp plausibly changes _when / whether_ one of
these gets populated (state the mechanism; keyword/table-name matches are not enough):

- **HIGH — signup / onboarding / session / identity timing.** Anything that lets a
  new-signup visit **never** receive `user_retailer_id` (not merely log early NULL
  events — current `visits_fill` uses `ignore nulls`), or shifts
  `retailers.created_at` / `first_confirmed_order_at` semantics. Breaks the engagement
  join, the F24H windows, _and_ fallback freshness. **(This is the incident class.
  Confirm the producer SQL still implements the broken path before HIGH+high.)**
- **HIGH — event-logging changes** that stop, delay, or rename the specific signals a
  gate reads: the `cart:add` / `cart:view` event map-keys, visit `started_at`/`ended_at`,
  `FIRST_ORDER` offer creation, `cart_items`, RBV impressions, OwF application events,
  the brand-order **FCO flag** (`ranks:is_retailer_first_confirmed`), payments/shipping
  fields, or `gclid` capture. The map-keys are warehouse `product_area`+`action_type`,
  not PETE names — confirm via `cdm/.../macros/action_mapping/` or `canonical.events`
  before HIGH+high (see `references/high-confidence-confirmation.md`).
- **HIGH — schema / type / nullability change** to any watched column named above.
- **MEDIUM — same surface, unclear mechanism.** Touches signup/onboarding/checkout/
  order-confirmation/attribution code but you can't trace a path to a watched column.

## What NOT to flag (false-positive control — READ THIS)

Return **NONE** (with a one-line reason) for these — they are the common false positives:

- **DS-internal changes:** edits to the LTV DAG, its SQL, model configs, or the readiness
  thresholds themselves. That is the owner's own code, not an _upstream_ data risk.
- **Downstream feature-table internals** (`production.*`, `etl_datascience.*`,
  `etl_knowledge_graph.*`, `etl.brand_daily_stats`, `retailer_relationship_features`, …)
  when the change does **not** alter how the underlying event/entity is produced. A
  BE/FE PR almost never touches these behaviorally; don't infer a risk just because the
  pipeline reads them.
- **Metadata / plumbing:** ownership/oncall/proto, product-area, config, styling,
  lint/tooling changes — even if the diff literally contains "canonical".
- **Population-only changes:** a change that only shifts _which_ users enter a flow
  (e.g. excluding guests, an extra signup step, more impression tiles) without
  changing _when/whether_ identity attaches → **MEDIUM at most**, usually NONE.
- **Unmapped analytics keys:** a client event whose `canonical.events` row is
  `product_area='other'` / null `action_type` cannot move `cart:view` / `cart:add`
  no matter how many times it fires.
- Any gate you cannot tie to a concrete mechanism visible in the diff. Do not flag on
  a threshold number alone.

## Failure signature (what you'd see if it breaks)

- **Branch A:** `perc_has_engagement` (or another `pecan_ready`/`guava_ready` term) drops
  for recent signup hours → `branch_pecan_guava_logic` sees no advancing ready hour →
  `skip_pecan_guava_prediction` → no new Pecan/Guava scores.
- **Branch B:** a `pGMV_ready` term (esp. `perc_has_fcos/fcob = 1`) fails → `skip_pgmv_prediction`.
- Either way: `etl_marketing.*` exports stall → fallback engages at 40h → degraded
  paid-bidding signal. Diagnostic SQL is in the runbook.

## How to refresh

Re-read both readiness SQLs, the predict/fallback DAGs, and the model feature config
when the LTV team changes a join, a window, a readiness threshold, the attribution
logic, or the fallback constants — then update the contract groups + trigger surface
here. Keep pointers, not pasted SQL; keep the runbook as the ops source of truth.
