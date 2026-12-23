# Analysis rules

What turns a number into a recommendation. Read before writing any narrative tab.

## Thresholds

| Signal                     | Threshold                      | What it means                                                       |
| -------------------------- | ------------------------------ | ------------------------------------------------------------------- |
| Spill : scan ratio         | > 1.0x                         | Query shape problem. Recommend restructure.                         |
| Spill : scan ratio         | 0.5x to 1.0x                   | Worth naming, not worth a recommendation on its own.                |
| Idle %                     | > 25%                          | Auto-suspend candidate. Check absolute credits before recommending. |
| Failure rate               | > 10%                          | Recommend investigation, regardless of cost.                        |
| Failure rate               | 5% to 10%                      | Note it, name the warehouse.                                        |
| Fail-safe : active storage | > 15%                          | Transient conversion candidate.                                     |
| Single workload share      | > 10% of attributed credits    | Always gets its own recommendation.                                 |
| Credits per 1k queries     | > 500                          | Expensive query shape, not a volume problem.                        |
| Sustained growth           | > 30% for 2+ consecutive weeks | Flag. See below.                                                    |

Thresholds are entry criteria, not conclusions. A warehouse idling 82% on 39 credits is
arithmetically alarming and financially irrelevant. Always check absolute dollars before a
percentage becomes a recommendation.

## Sustained growth: the flag rule

If a warehouse or owner shows greater than 30% week-over-week credit growth sustained across
two or more consecutive weeks in the window:

1. **Flag it with the actual numbers.** Three weekly credit figures and both growth percentages.
   Not "growing fast".
2. **Drill down** (query 16) to find out what is driving it. Backfill DAGs are self-limiting;
   steady-state pipelines are not. This distinction changes the recommendation completely.
3. **Note that cap-sensitivity modelling is available as a follow-on.**
4. **Stop. Ask the user before building any cap-sensitivity or quota modelling.** Do not build
   it speculatively.

If nothing crosses the bar, **leave cap enforcement out of the recommendations entirely**. Do
not include a "no action needed on caps" section; it is noise. The Growth Watch tab showing
flat numbers is sufficient.

Cap-sensitivity modelling (what-if analysis of specific daily credit quota levels, p90/p95/peak
thresholds, which queries each level would catch) is out of scope for the default workbook.

## Ranking recommendations

Rank by expected annual value, then by confidence, then by effort. A high-confidence $27k win
outranks a speculative $200k one, and say why in the recommendation.

Every recommendation needs: what we found (with numbers), what to do, dollar value, effort,
and a named owner. If you cannot name an owner, write "unassigned" — that is a real and
reportable state.

## Valuing a recommendation

- **Only claim what the data supports.** If a workload costs $36,507 per 21 days, a
  restructure claim of "50% reduction" must say it is an assumption.
- **Separate safe from theoretical.** Idle is the standard trap: the total looks large, but
  most of it sits as small percentages on huge warehouses where it is the unavoidable
  auto-suspend tail. Report the total and the safely-recoverable portion as two numbers.
- **Annualise from the window**, and say so: `value / days * 365`.
- **Exclude anything already fixed — but verify the fix, do not infer it.** The workbook is a
  list of open work. A shipped fix is not a finding. **A metric moving in the right direction is
  not evidence that anything was fixed.** Check the object's actual state before dropping a
  recommendation. This bites hardest on storage: RAW fail-safe fell from 243 TB to 13 TB, which
  looks like a transient conversion landing, but every RAW.KINESIS table was still permanent.
  The fail-safe fell because 2,300 TB of data was deleted and fail-safe is a 7-day trailing
  copy. The recommendation was still open; only its dollar value had changed.
  Query the state (`is_transient`, the parameter value, the merged PR) before excluding.

## Confidence

Every recommendation carries a confidence level about **the saving**, not the diagnosis.

| Level  | Means                                                                                                 | Example                                          |
| ------ | ----------------------------------------------------------------------------------------------------- | ------------------------------------------------ |
| HIGH   | Mechanism is deterministic; the number would survive an audit.                                        | Auto-suspend reduction: the arithmetic is fixed. |
| MEDIUM | Cost is measured, but the size of the recovery depends on a decision or a change nobody has made yet. | A query restructure whose reduction is unproven. |
| LOW    | A real problem, no defensible number on fixing it.                                                    | A failure rate whose cause is unknown.           |
| N/A    | No saving claimed.                                                                                    | Tag hygiene, monitoring-only flags.              |

State the reason in one line beside the level. A large MEDIUM should rank below a smaller HIGH,
and the confidence column is what makes that visible to a reader who only reads this tab.

## Criticality tiers

**There is no formal P0/P1/P2 register for pipelines at Faire.** Verified 2026-08-12 against
`airflow/include/config/default_args.py` (returns owner, pillar, pod only),
`airflow/ci_tests/ownership/` (attribution only) and Notion, where a unified criticality
definition is an open action item. Re-verify before each run rather than assuming.

If you present tiers, they are **assigned by this analysis** and must say so on the tab and in
Method. Default rule:

- **P0** — `canonical_*`, `prv_discovery_*`, `*offline_feature_generator*`,
  `*compute_offline_features`, `*retailer_ltv_low_latency*`. Canonical data layer, offline
  feature serving, live bidding signals.
- **P2** — `*backfill*`, `*benchmark*`, `ad-hoc`, `*scratch*`, `*sandbox*`, dated one-offs
  (`*_jul_2026`), untagged Mode service accounts, untagged named humans.
- **P1** — everything else. Scheduled production ETL.

State the weaknesses on the tab: it reads intent from names, cannot see downstream fan-out, and
counts workloads rather than runs. The credit columns are the corrective. The one real
machine-readable signal is `airflow/dags/sla_monitoring/config.py` (~120 DAGs with declared
SLAs) and it is the right basis for a second pass.

Warehouse verdict: **CAP** means a quota has non-production headroom to bite into before it
reaches critical work. **PROTECT** means it does not. Report exposure; do not propose quota
levels without being asked.

## Things that look like findings but are not

- **A warehouse with high idle % and trivial credits.** Arithmetic, not money.
- **A problem someone already solved.** Verify against GitHub and Slack before writing it up.
- **A service account running millions of cheap queries.** Check credits, not query count.
  Fivetran at 3.8M queries for 580 credits is fine.
- **Timeout tuning when timeouts are a rounding error in the failure count.** If a warehouse
  fails 1.09M queries and 37 are timeouts, timeout changes address 0.003% of the problem.
  Do not recommend a timeout change to fix a failure rate.
- **Total credits instead of compute credits.** Cloud services are largely free-tier absorbed.
- **Storage fail-safe on a database with a low churn ratio.** No lever there; the lever is
  retention. But check _why_ the ratio is low: a database mid-deletion shows an artificially
  low ratio for 7 days after the deletions stop, and it rebuilds as the database regrows.
  Plot `DATABASE_STORAGE_USAGE_HISTORY` over 120 days before concluding anything from a single
  day's fail-safe reading.
- **A high non-production share on a warehouse that is tiny.** LOADING is 278 workloads and 652
  credits: capping it risks all ingestion to save nothing.

## Reconciliation checks before delivering

1. Daily spend sums to the service-type total.
2. Warehouse compute credits are within ~2% of invoiced warehouse metering credits.
3. Derived credit rate is close to the contracted rate. If it is meaningfully higher, the
   account is in overage and every forward-looking number needs a caveat.
4. Attributed credits plus idle credits equals metered compute credits.
5. Top-n tabs state what share of the total they cover.
6. No formula range includes its own total row.

## Faire-specific context

- **Espresso.ai** routes queries through `_ESPRESSO_AI_*` warehouses and publishes mirror
  metering tables that re-attribute credits to the intended warehouse. Reading raw
  `ACCOUNT_USAGE` attributes that spend to the routing warehouse. Note it; do not silently
  present routing warehouses as if they were real workload owners.
- **Owner tags** come from the Airflow `query_tag` JSON. The authoritative owner-to-team
  registry is `airflow/ci_tests/ownership/` in `Faire/datascience`, synced from Workday.
  Anything inferred from DAG directory structure is a guess and must be labelled as one.
- **Duplicate owner strings** (`@name` and `name`) are common and split a person's apparent
  spend. Flag them; do not merge silently.
- **Contracted rates** effective 2026-04-01: $2.01 per credit, $15.34 per TB-month. Overage
  bills at $3.00 per credit and $23.00 per TB-month. Derive from the invoice view anyway.
- **Existing material**: monthly cost reports are posted in `#snowflake-costs`. A Snowflake
  Data Retention Policy exists in Notion (TTL of one year or less for tables over 20 TB) and
  is the right thing to cite for storage recommendations.
