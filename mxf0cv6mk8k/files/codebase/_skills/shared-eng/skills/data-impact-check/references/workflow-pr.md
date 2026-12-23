# Workflow — PR mode

Scan a backend/frontend PR for downstream data impact on the three MVP cards.

## Steps

0. Access check + run mode
1. Get the change (+ backtest pinning)
2. Screen against trigger surfaces (A: identity/session · B: other LTV gates)
3. Confirm mechanism against code
4. Score this PR only
5. Write the report

## 0. Access check + run mode

- Backend, frontend, `cdm` (canonical ETL), and `Faire/datascience` (LTV) are all
  read through the `github-remote` MCP server, not a local clone or `gh` CLI:
  `fetch_github_file_contents` to read a known path (pass `sha` to pin a backtest
  read to a specific commit), `search_github_code` first if a card's hardcoded path
  may have moved. Tool names above are the bare names; at runtime they are
  prefixed by the MCP server name in your environment (e.g.
  `mcp__github-remote__fetch_github_file_contents`). If tools are not found,
  check the server name in your MCP config.
- **Pick run mode** (see SKILL.md "Run mode"): **live** (default — read latest code) vs
  **backtest** (historical merged change — read downstream code as of its merge time).
  Default to live if unsure.

## 1. Get the change (and, if backtesting, pin downstream code to merge time)

Get the diff and PR metadata unless already provided by your orchestration's context.
Otherwise use the `github-remote` MCP server:

- `fetch_github_pull_request` (repo, pull_number) → title, body, author, labels,
  merged state, and the merge commit SHA.
- `fetch_github_diff` (repo, pull_number) → the PR's diff.

Capture the merge timestamp/commit (call it `TS`) — needed both to reason about
whether an experiment ramp preceded the merge, and to pin code in backtest mode.

**Live mode:** skip the pinning below — just read each card's code pointers at their
current path.

**Backtest mode — read downstream code as of `TS`, without a local clone:**

Resolve `TS` to a commit on each downstream repo's default branch, e.g.
`gh api "repos/Faire/<repo>/commits?until=<TS>&per_page=1" --jq '.[0].sha'`. Pass that
SHA as the `sha` param to `fetch_github_file_contents` for every card code pointer you
read in `cdm`/`datascience` at that era — no checkout needed. The PR's own diff is
already merge-time; for a _surrounding_ file from the PR's own repo, pass its merge
commit SHA to `fetch_github_file_contents` the same way. If a card's hardcoded path has
since moved, use `search_github_code` first to find where it lives today, then check
whether it existed under a different path at `TS`.

> Caveat: this pins downstream repos to the PR's merge timestamp — a good approximation,
> not perfect cross-repo alignment. It gives per-case fidelity; scoring many cases
> (precision/recall) still wants a batch harness on top.

## 2. Screen against trigger surfaces

Load the three impact cards. Skim the diff + PR title/body for the cards' trigger
surfaces. The LTV pipeline breaks whenever a BE/FE change alters _when / whether_ one
of its **gate signals** is populated — a **wider surface than the signup incident**.
Screen against **all** of it (both naming conventions — Kotlin camelCase and SQL
snake_case), not just identity:

**A. Identity / signup / session timing (the incident class — highest priority):**

- signup / onboarding / intermediate or "pending" user state / multi-step (two-phase) flow
- `retailerToken` / `userRetailerId` / `user_retailer_id` / retailer id on session
- session refresh timing — when the session first gains the retailer token/id
- event logging / analytics context / which identity fields ride on events
- retailer creation/promotion timing, `created_at`, `first_confirmed_order_at`,
  `signup_attribution_channel`

**B. Other LTV gate signals (same "when/whether populated" bar):**

- checkout / order confirmation / first-confirmed-order → the brand-order **FCO flag**
  (`ranks:is_retailer_first_confirmed`), payments / net-terms, shipping / free-shipping
- `FIRST_ORDER` offer creation (`production.offers`, name `%FIRST_ORDER%`) + 24h timing
- cart add / cart view events (`cart:add` / `cart:view` map-keys), `cart_items`
- retailer→brand impressions / RBV (`retailer_brand_visits`)
- Order-with-Faire (OwF) application flow (`retailer_launch_with_faire_*`)
- `gclid` capture / attribution (`utm_params['gclid']`, attributed-visit join)

- experiment settings/flags that gate any of the above (see workflow-experiment.md)

If nothing matches, this is very likely **NONE** — say why (what area the PR touches)
and stop. Do not manufacture risk for out-of-scope changes; the LTV card's
**"What NOT to flag"** list still governs (DS-internal SQL, downstream feature-table
internals, metadata/plumbing).

## 3. Confirm the mechanism against code (at the run-mode point in time)

For each candidate hit, open the card's code pointers and read how the watched column
is produced/consumed — **at latest for live mode, or at `$ASOF` for backtest mode** (step 1).
Authoritative file per signal (thin pointers — read fresh; the LTV card says which gate
each one feeds):

- **engagement/identity join, cart events, `gclid` capture** → `canonical.visits`:
  `cdm/airflow/dags/canonical/events/sql/visits_fill.sql` (+ `events_fill.sql`) — two-hop build.
- **`created_at` / `first_confirmed_order_at`, fallback freshness** → `canonical.retailers`:
  `cdm/airflow/dags/canonical/entity_retailers/sql/` (grep the folder).
- **FCO flag + order content** → `canonical.brand_orders`:
  `cdm/airflow/dags/canonical/entity_brand_orders/sql/order_stats.sql`
  (`is_retailer_first_confirmed` is set here).
- **`cart_items`** → `cdm/airflow/dags/bronze_layer/replicas/cart_items/update.sql`
  (replica = column contract only; behavioral producer is the backend cart service → PR diff).
- **`production.offers` (FIRST*ORDER), `retailer_brand_visits` (RBV),
  `retailer_launch_with_faire*\*` (OwF)** → `production.*` Fivetran replicas with **no cdm SQL**:
  the behavioral producer _is_ the backend PR — confirm the mechanism from the diff, and read
  the LTV readiness SQL below to see the exact column/filter the gate applies.
- **attribution** → `etl.retailer_attribution_details` (marketing ETL) joins
  `utm_params['gclid']`; the predict DAG's two sensors gate Google export freshness.
- **LTV gates (what each signal must satisfy)** →
  `datascience/airflow/dags/retailer_ltv/sql/pecan_guava_hourly_feature_stats_append.sql`
  (Branch A) and `pgmv_hourly_feature_stats_append.sql` (Branch B).

Turn a keyword match into a concrete mechanism: state exactly _how_ the change alters
when/whether the watched column is populated, trace that through the producer chain you
just read (remember `canonical.visits` is built across two hops), and name the specific
downstream check it would violate. State the mechanism explicitly, with the file(s) you
read as evidence — and if you can't articulate a mechanism from the code, say so and
lower the risk tier accordingly.

**Before posting HIGH + high confidence:** run
`references/high-confidence-confirmation.md`. A Swift/TS method named like the
gate key, or a single analytics call site, is not enough. Confirm the
warehouse `product_area`/`action_type` mapping, enumerate other emitters, and
re-read producer SQL at this run-mode's point in time. Refresh the tier
before the comment goes up.

## 4. Score this PR only

Do **not** search sibling PRs or "the stack" to invent risk that is not in
this diff. Later endpoint / wiring / ramp PRs get their own Faire Review
run — flag them then.

- A CREATE at `ZERO_PERCENT` that does not write the gated column is
  **NONE** on this PR, even if a later PR will wire the write path.
- If **this** PR _does_ introduce the identity/timing or FCO-write
  mechanism, HIGH+high **here** — do not wait for the XP/rollout PR.
  Authors skip those. Note "latent until ramp" in the report; do not
  drop confidence for it.
- If **this** PR is itself an XP rollout / ramp, run
  `workflow-experiment.md` (experiment mode). That is a different input,
  not a hunt through related PRs.

## 5. Write the report

Use the output contract in `SKILL.md` — delivered as a **non-blocking PR comment**.
Always include "Why this might not fire in staging / per-PR CI" when the change is
behavioral, volume-dependent, or experiment-ramped **in this PR** — that's the class this
whole skill exists for. In "Who should review", tag **both** the directly-impacted
table owner **and** the LTV pipeline owner for any HIGH/MEDIUM. LTV primary
reactor is the current RG DS on-call in `#data-alerts-retailer-growth` (PagerDuty
`PTMH80H`); `@daniel.gleason` is DRI fallback — do not DM the DRI first. Faire
Review cannot post to Slack; the comment must tell the author to paste HIGH/MEDIUM
into that channel and @ on-call.
