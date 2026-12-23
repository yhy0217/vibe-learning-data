---
name: monolith-commit-report
description: >
  Generates a short report on where one team's backend commits landed over a recent window:
  still in the monolith, or in the service they are meant to be building. Reads the
  commit-location metric table in Snowflake, scoped to one pod, and writes a
  under-100-line summary a team lead can read in five minutes. Use for requests like "generate a
  report on the monolith commits from the <X> team", "how much of <team>'s work is still landing
  in the monolith", "monolith commit report for <pod>", "is <team> committing to their target
  service", or any request to audit a team's commit placement against the orders service
  boundary. Do NOT use to change the metric or its orders whitelist — this skill reports, it
  never edits the metric.
disable-model-invocation: true
metadata:
  id: 7cf3eaa9-4b4f-42c6-9b8a-2119d22b6fec
  version: 5
  product_area: SERVICE_EXTRACTION
---

# Monolith commit report

Answers one question for one team: **how much of their recent work added code to
the monolith, and what was that work?**

The output is deliberately small. A team lead reads it in under five minutes and
either acts or doesn't. Sections that prove the data is trustworthy — access
checks, count validation, week-by-week trends — are omitted from the report: the
team knows its own work and will spot a wrong theme instantly. You still **run**
those checks; you just don't spend the reader's attention on them.

Follow `references/report-template.md` verbatim. It is the deliverable's shape,
and its 100-line ceiling is a hard limit.

## Terminology

- **service** — a top-level module (`shipping`, `catalogs`, `payments`, …)
- **monolith** — the `:backend` service, which we are trying to empty out
- **module** — a module path as the table stores it, e.g. `:backend:backend-orders`
- **fake orders service** — monolith paths already in their orders-service target
  location, credited as if the service existed. Defined by seven whitelist CTEs in
  the table's definition (see Step 2).
- **ships in the monolith** — the file is in the dependency closure of the monolith
  deployable, `//backend/src/main/kotlin:backend_bin`. This, not the directory a
  file sits in, is what ties a commit to the monolith (see Step 6).

## Step 1 — Validate access, then stop or proceed

Check both. If either fails, stop and say which, what you tried, and the exact
error. Do not produce a partial report, and do not reconstruct the
categorisation yourself — the whitelist it encodes is the entire point.

1. **Snowflake** — `SELECT CURRENT_ROLE(), CURRENT_WAREHOUSE()`, then confirm you
   can read both `ANALYTICS.PROJ_ENG_SCORECARD_METRICS.ENGINEERING_COMMIT_LOCATION`
   and `ANALYTICS.GITHUB.*` (for PR titles).
2. **Repo** — a `faire/backend` checkout, so you can inspect sampled commits.
3. **Bazel** — `bazel query` must run in that checkout; Step 6 needs it. If it
   cannot, still write the report, but take each commit's link to the monolith
   from `monolith_modules` and say so in Caveats.

If the table is missing, the ETL has never published. Say so and stop; do not
fall back to rebuilding the metric from source tables.

A row count is **not** an aliveness check. The table is rebuilt daily, so a
stalled ETL leaves it non-empty but stale, and a report can then come back empty
or half-covered for the requested window while every query succeeds. Freshness is
checked properly in Step 4's gate, against `MAX(commit_created_at)`.

## Step 2 — Know where the metric is defined

`ANALYTICS.PROJ_ENG_SCORECARD_METRICS.ENGINEERING_COMMIT_LOCATION` is **one row
per commit SHA** and is the single source of truth for the categorisation. You
query it directly — there is no query to fetch and no CTEs to assemble.

- **Definition:** `airflow/dags/codeless_etl/proj_eng_scorecard_metrics/engineering_commit_location/base.sql`
  in `faire/datascience`. Its header comments document every owner decision
  behind the whitelist — read them to write the "why monolith" column. Its
  `README.md` documents the columns.
- **Orders boundary:** [Orders Service Proposal](https://app.notion.com/p/faire/Orders-Service-Proposal-3792efb5c25a80dc850ee9ead3489613).
- **Background:** [Measuring Orders Commits in the Monolith](https://app.notion.com/p/faire/Measuring-Orders-Commits-in-the-Monolith-3bb2efb5c25a801bbda4e224f9cfe659).

The same table backs the weekly Mode report, so this report and that dashboard
cannot disagree. That is the point of reading it rather than re-deriving it.

**How the table decides "monolith".** The test is deployable-scoped: a commit
counts when the release tool says the `backend` deployable was affected **and** the
commit touched non-orders product code outside the shared directories (`core`,
`protos`, `events`, `bazel`, …). That code can live in any service directory. The
release-tool verdict is per commit, not per file, so once it holds, **every**
non-orders service file in the commit is listed in `monolith_modules` — including
service code the monolith never builds. A `:carts` change shipped alongside an edit
to a `protos-backend-carts` proto the monolith depends on lists `:carts` as the
monolith module, although the proto is the only thing that ships. Never present
`monolith_modules` or `module` as the reason a commit is monolith work; Step 6
finds the reason.

## Step 3 — Fix the window, then resolve the pod

**The window comes from the request.** Two months is the fallback when no period
is named — not a default to leave in place. Six months asked for and two months
queried produces a report that is internally consistent and describes the wrong
period, which nothing downstream will catch. Settle it now and use the same
window in every query; `references/querying-the-table.md` has the forms.

`pod` and `pillar` are free-text-ish. Never guess the spelling — and resolve it
against the table itself, so the value you filter on is exactly the value the
report counts:

```sql
SELECT pillar, pod, COUNT(*) AS commits
FROM ANALYTICS.PROJ_ENG_SCORECARD_METRICS.ENGINEERING_COMMIT_LOCATION
WHERE commit_created_at >= <WINDOW_START>
GROUP BY 1, 2 ORDER BY 3 DESC;
```

Case and connector words drift ("Fintech and Ops" → `Fintech And Ops`). If
several pods match, or the name is a pillar spanning pods, pick the closest, say
which you chose in your response to the user, and continue. Only stop to ask if
nothing plausibly matches.

Commits whose PR could not be attributed read as `pod = 'Unknown'`. That share
is larger on the most recent weeks, because attribution resolves a day or two
behind. Don't report `Unknown` as if it were a team.

## Step 4 — Pull the commits

One `SELECT` with a `WHERE` clause is the whole job.
`references/querying-the-table.md` has the query, the PR-join trap that will
inflate your counts if you skip it, and both gates. Read it before writing SQL.

Two gates, both before you read any number:

- **Coverage and freshness.** The table retains 13 months, so a longer window
  returns only what is retained, silently — if the requested start predates the
  earliest available commit, the report's date range and a caveat must say so.
  And because the rebuild is daily, check `MAX(commit_created_at)` too: a stalled
  ETL leaves the table populated but stale, which reads as a quiet team rather
  than a broken pipeline. Stop on a stale table.
- **Integrity.** Your row count must equal `COUNT(DISTINCT sha)`, and no commit
  may resolve to an `(unknown)` module or package. A row count above the
  distinct-SHA count means the PR join fanned out, and every total below is
  inflated — fix it, don't report it.

## Step 5 — Categorize

The decisive test is **`has_monolith_code`** (a `BOOLEAN`). Any commit that wrote
non-orders monolith code counts, including one that also touched an orders path:
the monolith code still has to be migrated later, so a commit does not escape by
having some files in the right place. There is no neutral "mixed" bucket.

| Bucket                      | Condition                                                                             |
| --------------------------- | ------------------------------------------------------------------------------------- |
| **Monolith** (the headline) | `has_monolith_code`                                                                   |
| Orders — correctly placed   | `has_orders_path AND NOT has_monolith_code`                                           |
| Other services only         | `NOT has_orders_path AND NOT has_monolith_code AND commit_type = 'multiservice_only'` |
| Core / shared infra         | `commit_type = 'core_and_shared_infra'` — excluded from ratios                        |

`commit_type` alone is insufficient: `multiservice_only` also covers commits that
touched only a real extracted service and never went near orders.
`has_orders_path` is what separates orders credit from that.

The first three buckets partition every commit expressing a placement decision;
confirm they sum to total minus core/shared infra.

**Two headline percentages, both required.** They have different denominators, so
they are not each other's complement — report both, never derive one from the
other, and state both formulas in one line under the headline so readers do not
expect them to add to 100%:

- **Monolith share** — _monolith ÷ (monolith + orders)_. Orders-centric: it grants
  correct-placement credit only to commits landing in an orders path, so the
  "Other services only" bucket is outside its denominator entirely. A pod whose
  target service is not orders therefore scores high here on work that genuinely
  did leave the monolith.
- **Service share** — _multiservice_only ÷ (total − core/shared infra)_, i.e.
  _(orders + other services only) ÷ (monolith + orders + other services only)_.
  Every commit that expressed a placement decision is in the denominator; only
  the core/shared-infra bucket is excluded.

"Core commits" in the service share means the whole `core_and_shared_infra`
bucket, which is broader than the literal `core/` directory: it is every commit
touching only `shared_dirs` (`core`, `protos`, `events`, `bazel`, build tooling,
scripts, …). That bucket is the only exclusion; monolith commits stay in the
denominator.

## Step 6 — Find what ties each commit to the monolith

For every monolith commit, find the changed files that actually ship in the
monolith, and name **those** in the report. Mechanics, queries and the script are
in `references/querying-the-table.md` under "What ties a commit to the monolith".
Each commit gets one kind:

| Kind                     | Test                                                                                       | Monolith via                                            |
| ------------------------ | ------------------------------------------------------------------------------------------ | ------------------------------------------------------- |
| `backend-code`           | `monolith_modules` has a `:backend` entry                                                  | those `:backend…` entries                               |
| `loaded-service-module`  | otherwise, a changed non-orders service file ships in the monolith                         | that file's module, e.g. `:layout:layout-migrating`     |
| `shared-dependency-only` | otherwise, only changed `core`/`protos`/`events`/… files ship                              | that shared module, e.g. `:protos:protos-backend-carts` |
| `orders-code-only`       | otherwise, only changed orders-credited files ship (`backend/`, `orders/orders-migrating`) | that orders module                                      |
| `nothing-ships-today`    | no changed file ships in the monolith at the checkout's HEAD                               | `monolith_modules`, flagged as unexplained              |

`shared-dependency-only` commits are in the monolith bucket only because a
shared-library edit made the release tool mark `backend` affected; their service
files do not ship in the monolith. `orders-code-only` commits are the same with
orders-service code as the trigger. Say exactly that wherever one appears, count
each kind, and list the counts under "Boundary calls to check". Do not move them
out of the monolith bucket — the numbers must still match the table.

## Step 7 — Themes

Cluster into 4–8 themes from PR titles and modules. Every commit lands in exactly
one; counts must sum to the total; use an explicit "Other" bucket rather than
letting commits vanish.

- **Match on PR titles, not full commit messages.** Message bodies carry
  boilerplate test plans (`bazel test //...`) that will silently inflate a
  "mechanical churn" bucket by an order of magnitude.
- Separate domain work from mechanical churn (Bazel/Detekt rollouts, dependency
  bumps, injector-cache cleanup) — conflating them is the most misleading thing
  this report can do. Do not assume the split; some pods have almost no churn.
- Verify ambiguous themes with `git show --stat <sha>` rather than inferring a
  project from an unverified ticket prefix.
- **Keep "Other" under ~15% of commits.** A large Other bucket is the failure
  mode of this section: it sorts near the top of the table and tells the lead
  nothing. If it grows past that, split the biggest cluster inside it into a
  named theme and repeat.
- Note which themes are service-extraction work versus new monolith feature work.
- A theme's "Monolith via" is the one or two most common Step 6 "monolith via"
  modules among its monolith commits — never the `module` column, which can name
  service code the monolith does not build.

## Step 8 — Write the report

Follow `references/report-template.md`. **The report is the deliverable: put its
full text in your reply to the user.** Write it to a file as well if you were
given a path, but never reply with a summary plus a pointer to the file — the
reader asked for a report, not for directions to one. Keep any notes on how you
produced it out of the report itself; a sentence in your reply is the right home
for a caveat you worked around.

Then check, in order:

1. Under 100 lines.
2. Theme counts sum to the total.
3. **Every number in the report traces to a query result, not to another table
   inside the report.** Three specifically:

   - The headline's biggest monolith driver — module _and_ count — comes from
     ranking Step 6's "monolith via" modules, as in "Ranking modules for the
     headline" in `references/querying-the-table.md`. A module's commits are
     spread across several themes, so the theme table cannot rank modules;
     reading the driver off it has already shipped an inverted ranking with a
     wrong count. Ranking the `module` column instead names modules whose code
     never ships in the monolith.
   - The monolith share is recomputed as _monolith ÷ (monolith + orders)_ from the
     bucket counts, not carried over from any intermediate working.
   - The service share is recomputed as _multiservice_only ÷ (total − core/shared
     infra)_ from the same bucket counts. Do **not** get it by subtracting the
     monolith share from 100: the two use different denominators, so that
     subtraction ships a wrong number.

   These are the numbers the sum-check in (2) cannot protect: the theme columns
   can add up perfectly while the headline names the wrong module. If you
   delegated any counting, re-derive rather than trust the returned figure.

4. Every sampled commit's "why" names what ties it to the monolith, from Step 6:
   the `backend/` code it changed (and, inside `backend/`, the rule that fired — a
   monolith path outside the orders modules, a specific `NON_ORDERS_*` exclusion,
   or a shared host module that missed `ORDERS_PACKAGES_IN_SHARED_MODULES`), the
   service module the monolith loads, or the shared dependency. No row names a
   module none of whose changed files ship in the monolith as the reason. For a
   mixed commit, explain the **monolith** files; the orders files are not why it
   is in the bucket.
5. No section restored that the template omits.

Where a boundary call is genuinely arguable, list it under "Boundary calls to
check" with which way it currently falls. When the docs are fuzzy, the standing
rule is **default to monolith, not orders** — over-crediting monolith work as
correctly-placed is the failure mode being guarded against. Never edit the
whitelist from this skill: it lives in `base.sql` in `faire/datascience`, its
entries encode owner decisions, and changing one silently rewrites the metric's
history for the Mode dashboard too. Report the disagreement and let the owner
decide.
