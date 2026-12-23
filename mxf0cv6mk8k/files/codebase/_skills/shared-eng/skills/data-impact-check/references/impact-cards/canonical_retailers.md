# Impact Card — `canonical.retailers`

> Thin, pointer-based contract for the data-impact-check skill. Read the linked
> code fresh each run.

## Ownership / notify

- **Owner:** PAE (retailer entity), surfaced through canonical / Analytics Platform.
- **Producer repo:** `Faire/cdm` (read via the `github-remote` MCP server's
  `fetch_github_file_contents` / `search_github_code`, no local clone needed).
- **Who to tag for review — BOTH:** (1) the **table owner** — PAE (retailer entity) +
  Analytics Platform (canonical) + change author; **and** (2) the **LTV pipeline owner —
  RG DS on-call** (`#data-alerts-retailer-growth`, primary reactor via PagerDuty `PTMH80H`; DRI fallback `@daniel.gleason` — do not DM the DRI first),
  the known critical downstream that uses this table as the retailer spine and as the sole
  input to the LTV fallback. A `canonical.retailers` change is a direct upstream hit to
  LTV — tag both.

## Authoritative latest code (READ THESE — they change)

- `cdm/airflow/dags/canonical/entity_retailers/` — retailer entity build (creation,
  promotion, attribution channel). Grep the folder for the `id` and `created_at` producers.
- `datascience/airflow/dags/codeless_etl/etl/retailer_attribution_details/fill.sql` for `signup_attribution_channel`
- `cdm/airflow/dags/canonical/entity_retailers/sql/visits.sql` — retailer↔visit linkage.
- Column metadata: `datascience/metadata-intake/snowflake/analytics/canonical/retailers.yaml`
  (if present).

## Watched columns

- **`id`** — the retailer primary key; join target for `visits.user_retailer_id` and
  for LTV scoring/exports.
- **`created_at`** — signup timestamp; drives LTV F24H windows (`datediff(minute,
created_at, ...) <= 1440`) and fallback freshness (LTV fallback reads only
  `canonical.retailers`, so CR staleness == fallback staleness).
- **`first_confirmed_order_at`** — the key for the LTV **pGMV branch** (which scores
  only retailers with an FCO). Late/missing/shifted FCO timestamps empty or skew that
  branch's readiness (`perc_has_fcos/fcob = 1`). Derived from first-confirmed-order
  events, so an order-confirmation behavior change can move it.
- `signup_attribution_channel` — bucketed into Paid Non-Brand etc.; gates which
  retailers each LTV model scores and which get Google/Bing/FB exports.

## The implicit contract a downstream consumer assumes

- A **RETAILER row exists (and is timely) as soon as a user signs up**, with a stable
  `id` and an accurate `created_at`. Anything that delays _when_ a retailer becomes a
  `RETAILER` (vs a pending state), or shifts `created_at` semantics, changes the
  population LTV scores and the F24H window boundaries.
- `signup_attribution_channel` semantics are stable; a reclassification silently
  changes which retailers are eligible for paid-bidding exports.

## Trigger surfaces — a BE/FE change is risky to this card if it changes the following

- **Retailer creation/promotion timing** — pending retailer states, deferring the
  RETAILER role to a later onboarding step, changing which step writes the retailer.
- **`created_at` / signup-timestamp semantics** (e.g. stamping it at a different step).
- **First-confirmed-order timing / flagging** — anything that shifts when a retailer's
  first confirmed order is recorded or how it's marked (feeds `first_confirmed_order_at`
  and the LTV pGMV branch).
- **Attribution channel classification** (how a signup is bucketed into paid/organic/etc).

## Failure signature if broken

- Fewer/late new-retailer rows, or shifted `created_at`, degrade LTV readiness and
  fallback freshness. Attribution reclassification changes export eligibility silently.

## How to refresh

Re-read the retailers entity build when cdm changes retailer creation/promotion or
attribution logic; update watched columns and trigger surfaces accordingly.
