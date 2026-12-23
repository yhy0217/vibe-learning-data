# Impact Card — `canonical.visits`

> Thin, pointer-based contract for the data-impact-check skill. Read the linked
> code fresh each run; do not trust the SQL snippets here as current.

## Ownership / notify

- **Owner:** Analytics Platform (a.k.a. Data Platform). Canonical ownership sits
  with Analytics Platform (being consolidated from Data Infra).
- **Producer repo:** `Faire/cdm` (read via the `github-remote` MCP server's
  `fetch_github_file_contents` / `search_github_code`, no local clone needed).
- **Who to tag for review — BOTH:** (1) the **table owner** — Analytics Platform
  (canonical) + change author; **and** (2) the **LTV pipeline owner — RG DS on-call**
  (`#data-alerts-retailer-growth`, primary reactor via PagerDuty `PTMH80H`; DRI fallback `@daniel.gleason` — do not DM the DRI first), the known
  critical downstream consumer (see the LTV card). A `canonical.visits` change is a
  direct upstream hit to LTV — tag both.

## Lineage (two hops — read BOTH)

`canonical.events` → `canonical.daily_visit_stats` (per `(ds, visit_id)` chunk) →
`canonical.visits` (per `visit_id`). Verified in `cdm/.../events/factory.py`:
`daily_visit_stats_fill.sql` builds `daily_visit_stats`, then `visits_fill.sql` reads
`daily_visit_stats` to build `visits`. A per-visit identity column's value can be
decided at _either_ hop, so always read the **whole producer chain** — don't assume
the final table's SQL is where a column's value is selected.

## Authoritative latest code (READ THESE — they change)

- **`cdm/airflow/dags/canonical/events/sql/daily_visit_stats_fill.sql`** — PRIMARY.
  The `first_user_info` CTE selects `user_id` / `user_retailer_id` per `(ds, visit_id)`.
  **How** it selects — first row unconditionally vs. first non-null value — determines
  whether a visit whose earliest events carry no identity keeps a real id or goes NULL.
  Read the current selection logic in the file.
- `cdm/airflow/dags/canonical/events/sql/visits_fill.sql` — aggregates
  `daily_visit_stats` across `ds` into one visit row (currently via `first_value(...)
ignore nulls`). Note this cross-`ds` step only helps a _multi-day_ visit; a single-day
  visit has one chunk, so its id is whatever that chunk holds.
- `cdm/airflow/dags/canonical/events/sql/visits_create.sql` — visit table schema.
- `cdm/airflow/dags/canonical/events/sql/events_fill.sql` — how raw events populate
  `user_retailer_id` per event (upstream of the daily aggregation).
- `cdm/airflow/dags/canonical/events/factory.py` — the DAG wiring (events →
  daily_visit_stats → visits) if you need to re-confirm the lineage.
- Column metadata: `datascience/metadata-intake/snowflake/analytics/canonical/visits.yaml`
  (`user_retailer_id`, `num_events_by_action`, `utm_params`).

## Watched columns

- **`user_retailer_id`** — the join key from a visit to the retailer; the LTV
  readiness join depends on it. Highest blast radius.
- `user_id` — visitor identity; still populated when retailer id is not.
- `num_events_by_action` — per-visit event counts keyed `"{product_area}:{action_type}"`
  (e.g. `cart:add`, `cart:view`); feeds LTV engagement features.
- `utm_params` (esp. `gclid`) — feeds Google attribution join.
- (lower blast radius, listed for completeness — rarely a BE/FE behavioral trigger)
  `id` — the visit key joined by `retailer_attribution_details.marketing_signup_attributed_visit_id`
  in the LTV attribution sensor/export; `started_at` / `ended_at` — feed LTV engagement
  duration and the 24h-maturity check.

## The implicit contract a downstream consumer assumes

- For a **new signup**, the retailer's first-24h visits are findable via
  `canonical.visits.user_retailer_id = canonical.retailers.id` at a high match rate
  (the LTV readiness check gates on ≥90% — see the LTV card / SQL). This contract is
  **not** encoded in the visits schema — it lives in the downstream pipeline, so a
  change can satisfy the schema and still violate it.
- `user_retailer_id` is a _per-visit_ value aggregated from many events; a visit can
  legitimately span a login/onboard transition, so _when_ identity attaches to events
  determines whether the visit row gets a real id or NULL.

## Trigger surfaces — a BE/FE change is risky to this card if it changes the following

- **When/whether `user_retailer_id` (or the Kotlin `userRetailerId` / `retailerToken`
  fields) is attached to logged events**, especially during signup/onboarding.
- **Signup/onboarding flow shape** — splitting signup into multiple steps/API calls,
  introducing intermediate/"pending" user states, or deferring retailer
  creation/promotion to a later step.
- **Session handling** — when the session first gains the retailer token/id (e.g. a
  post-onboard session refresh) relative to when events are logged.
- **Event logging middleware / analytics context** that decides which identity fields
  ride along on events.
- Renames/removals of the event field that becomes `user_retailer_id` (schema case —
  easy to detect).

## Failure signature if broken

- NULL rate of `user_retailer_id` at the _visits_ level barely moves (visitors who
  never sign up dominate the denominator), so it looks fine. The real symptom is the
  **new-retailer → first-visit match rate** collapsing — which surfaces downstream in
  the LTV readiness gate, not on this table's own null-rate metric.

## How to refresh

Re-read `visits_fill.sql` / `events_fill.sql` when cdm changes the visit aggregation
or event identity population; update the "watched columns" and the note about the
current `user_retailer_id` selection logic. Keep it as pointers, not pasted SQL.
