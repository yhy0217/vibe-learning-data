# Querying the commit-location table

`ANALYTICS.PROJ_ENG_SCORECARD_METRICS.ENGINEERING_COMMIT_LOCATION` is already one
row per commit SHA, with the file-level evidence that explains each commit's
category. There is nothing to assemble — you filter it.

Columns are documented in the table's `README.md` in `faire/datascience`
(`airflow/dags/codeless_etl/proj_eng_scorecard_metrics/engineering_commit_location/`).

## Set the window first

Every query below refers to `<WINDOW_START>`. Decide it once, from the request,
and substitute the **same** expression everywhere — pod resolution, the main
query, and both gates. When the request also names an end date, add
`AND commit_created_at < <WINDOW_END>` (the day after the last included day) to
every query that filters on `<WINDOW_START>`; without it the window runs to the
newest commit. Two different windows in play is how a report ends up with
themes that don't sum to its own headline.

```sql
DATEADD(MONTH, -2, CURRENT_TIMESTAMP)   -- no window asked for: use this
DATEADD(MONTH, -6, CURRENT_TIMESTAMP)   -- "last six months"
DATEADD(WEEK,  -3, CURRENT_TIMESTAMP)   -- "the last three weeks"
'2026-01-01'::TIMESTAMP                 -- an explicit start date
```

Two months is only the fallback when the request names no period. If someone asks
for six or twelve months and a `-2` is left in place, every query still runs and
every count still sums — the report just silently describes a different, shorter
period than the one requested. Substitute the window before writing any SQL, and
state the period you used in the report header.

## The query

```sql
SELECT
  c.sha, c.week, c.commit_created_at, c.pr_type, c.commit_type,
  c.module AS primary_module, c.package AS primary_package,
  c.has_orders_path, c.has_monolith_code,
  c.files_changed, c.orders_files, c.monolith_files,
  c.monolith_modules, c.monolith_packages, c.orders_modules, c.orders_packages,
  i.TITLE  AS pr_title,
  i.NUMBER AS pr_number
FROM ANALYTICS.PROJ_ENG_SCORECARD_METRICS.ENGINEERING_COMMIT_LOCATION c
LEFT JOIN ANALYTICS.GITHUB.COMMIT_PULL_REQUEST cpr ON cpr.commit_sha = c.sha
LEFT JOIN ANALYTICS.GITHUB.PULL_REQUEST pr         ON pr.id = cpr.pull_request_id
LEFT JOIN ANALYTICS.GITHUB.ISSUE i                 ON i.id = pr.issue_id AND i.pull_request = TRUE
LEFT JOIN ANALYTICS.GITHUB.COMMIT mc
  ON mc.sha = pr.merge_commit_sha AND mc.repository_id = i.repository_id
WHERE c.pod = '<POD>'
  AND c.commit_created_at >= <WINDOW_START>
QUALIFY ROW_NUMBER() OVER (
  PARTITION BY c.sha
  ORDER BY IFF(mc.committer_date IS NOT NULL, 0, 1), mc.committer_date DESC, pr.id DESC
) = 1
ORDER BY c.week, c.commit_type, c.sha;
```

Filter the window on `commit_created_at`, not `week`: `week` is the commit's week
truncated to its start, so comparing it to a window boundary silently pulls in
part of an extra week.

## The PR join fans out — the QUALIFY is not optional

`COMMIT_PULL_REQUEST` maps a SHA to _every_ PR that carries it, so a
cherry-picked or re-landed commit matches more than one. Measured on one pod over
two months: **1,292 commits became 1,345 rows, with 53 SHAs matching multiple
PRs.** Drop the `QUALIFY` and every count in the report is inflated by a few
percent, with nothing in the output looking wrong.

The table carries no `pull_request_id`, so nothing upstream has de-duplicated
this for you. The validation gate below is what catches it.

**Pick the same PR the table picked.** The `QUALIFY` above is not an arbitrary
tiebreak — it reproduces the rule `base.sql` uses to choose a commit's canonical
PR: prefer merged, then the latest merge time, then the highest `pr.id`. That is
the PR whose pillar, pod and `pr_type` are already on the row. Order by
`i.NUMBER` instead and the title and link can come from a _different_ PR than the
one that set the attribution — measured at 49 of 1,292 commits (3.8%) on one pod
over two months, which is enough to move a theme. `merge_commit_sha` is why the
`mc` join is there, and `i.pull_request = TRUE` keeps plain issues out.

**Link PRs with `i.NUMBER`, never with `pull_request_id`.**
`COMMIT_PULL_REQUEST.pull_request_id` is GitHub's internal row id — a 10-digit
number like `3892697318`. The number a human needs is
`ANALYTICS.GITHUB.ISSUE.NUMBER`, six digits today. Both look plausible in a URL,
so a report built on the wrong one ships with every link broken and nothing in the
output looks off. Sanity-check before publishing: a Faire backend PR number has
six digits, and `https://github.com/faire/backend/pull/<n>` must resolve.

**PR titles, not commit messages.** Titles come from the `ISSUE` join above. The
`mc` join touches `ANALYTICS.GITHUB.COMMIT` only for a keyed `merge_commit_sha`
lookup, which is cheap — do not extend it to pull message bodies. That table is
~55M rows, and the bodies carry boilerplate test plans (`bazel test //...`) that
wreck theme clustering. Titles are what Step 7 should match on.

## Reading the evidence columns

- `has_monolith_code` is the decisive test for "this commit added to the
  monolith". True even when the commit also touched an orders path.
- `has_orders_path` and `has_monolith_code` are `BOOLEAN` — use them directly
  (`WHERE c.has_monolith_code`), not `= 1`.
- `monolith_modules` / `monolith_packages` list every non-orders, non-shared file
  of a commit the release tool says affected `backend` — not the files that
  affected it. Outside `backend/` they routinely name service code the monolith
  never builds. Use them only to find the `:backend…` entries; everything else
  comes from "What ties a commit to the monolith" below.
- Those four path columns are **`NULL`** when the commit has no such files. The
  table applies `NULLIF` to the underlying `LISTAGG`, so `IS NULL` is correct and
  `= ''` will never match.

## The headline numbers

Both headline percentages come from this one query. Step 8 requires each to trace
to a query result, and neither may be derived from the other — they have different
denominators.

```sql
SELECT COUNT(*)                                                    AS commits,
       COUNT_IF(has_monolith_code)                                 AS monolith,
       COUNT_IF(has_orders_path AND NOT has_monolith_code)         AS orders_correct,
       COUNT_IF(NOT has_orders_path AND NOT has_monolith_code
                AND commit_type = 'multiservice_only')             AS other_services_only,
       COUNT_IF(commit_type = 'core_and_shared_infra')             AS core_shared,
       -- Monolith share: monolith / (monolith + orders).
       ROUND(100.0 * COUNT_IF(has_monolith_code)
             / NULLIF(COUNT_IF(has_monolith_code
                               OR (has_orders_path AND NOT has_monolith_code)), 0), 1)
                                                                   AS pct_monolith,
       -- Service share: multiservice_only / (total - core/shared infra).
       ROUND(100.0 * COUNT_IF(commit_type = 'multiservice_only')
             / NULLIF(COUNT_IF(commit_type <> 'core_and_shared_infra'), 0), 1)
                                                                   AS pct_service_only
FROM ANALYTICS.PROJ_ENG_SCORECARD_METRICS.ENGINEERING_COMMIT_LOCATION
WHERE pod = '<POD>'
  AND commit_created_at >= <WINDOW_START>;
```

`monolith + orders_correct + other_services_only + core_shared` must equal
`commits`. If it does not, the buckets are not partitioning and both percentages
are wrong.

`pct_service_only`'s denominator excludes the whole `core_and_shared_infra`
bucket — `core`, `protos`, `bazel`, build tooling and the rest of `shared_dirs`,
not just the literal `core/` directory. Monolith commits stay in it.

## What ties a commit to the monolith

SKILL.md Step 6. Work in `.scratchpad/monolith-report/` (gitignored); none of these
files belong in the report PR.

**1. The monolith's dependency closure**, once per report, as repo paths:

```bash
mkdir -p .scratchpad/monolith-report
bazel query --output=label \
  'kind("source file", deps(//backend/src/main/kotlin:backend_bin))' \
  | grep '^//' | sed -E 's#^//##; s#^([^:]*):#\1/#' | sort -u \
  > .scratchpad/monolith-report/closure.txt
```

About 29k paths. On a cold checkout Bazel loads ~2,900 packages first, which takes a
few minutes; after that the query takes seconds. Test sources are not in it, which is
correct: tests never ship. The closure is the checkout's `HEAD`, not each commit's —
a dependency added or removed since a commit landed shifts its answer, which is what
`nothing-ships-today` usually means.

**2. The commits**, from the main query, one line per monolith commit:
`sha<TAB>monolith_modules` in `.scratchpad/monolith-report/commits.tsv`.

**3. Their changed files** — only for commits with no `:backend` monolith module,
since a `backend/` change explains itself. Same file table `base.sql` reads, tests
dropped:

```sql
SELECT c.sha, cf.filename
FROM ANALYTICS.PROJ_ENG_SCORECARD_METRICS.ENGINEERING_COMMIT_LOCATION c
JOIN ANALYTICS.GITHUB.COMMIT_FILE cf ON cf.commit_sha = c.sha
WHERE c.pod = '<POD>'
  AND c.commit_created_at >= <WINDOW_START>
  AND c.has_monolith_code
  AND NOT REGEXP_LIKE(c.monolith_modules, '(.*, )?:backend(:[^,]*)?(, .*)?')
  AND NOT REGEXP_LIKE(cf.filename, '.*/src/(test|integrationTest|componentTest|testFixtures)/.*')
ORDER BY c.sha, cf.filename;
```

Measured on one pod over four weeks: 77 commits, 749 rows. The rows have to reach
`.scratchpad/monolith-report/files.tsv` as `sha<TAB>filename`, so fetch them in
whatever form your Snowflake tool can write to disk. If it saves an oversized
response to a file, run the query once and check the saved row count; otherwise
page with `LIMIT`/`OFFSET` until a page comes back short. Build `commits.tsv` from
the main query the same way.

**4. Classify:**

```bash
python3 .agents/skills/monolith-commit-report/scripts/monolith_via.py \
  .scratchpad/monolith-report/closure.txt \
  .scratchpad/monolith-report/commits.tsv \
  .scratchpad/monolith-report/files.tsv \
  > .scratchpad/monolith-report/via.tsv
```

One line per commit: `sha`, kind, "monolith via" modules, and an example shipped
file for the "why monolith" column. Every commit in `commits.tsv` gets a line, so the
kinds sum to the monolith count — check that they do. The script's `SHARED_DIRS` is
a copy of `shared_dirs` in `base.sql`; if `base.sql` changes that list, change the
script to match.

Measured on one pod over four weeks, 159 monolith commits: 82 `backend-code`, 38
`loaded-service-module`, 33 `shared-dependency-only`, 3 `orders-code-only`, 3
`nothing-ships-today`. In
the same window the `module` column named `:carts`, `:layout` and `:shipping` for
commits whose only shipped change was a proto or an `events` class.

## Ranking modules for the headline

The headline names the biggest monolith driver by module. Rank Step 6's "monolith
via" modules, counting each commit once per module:

```bash
cut -f3 .scratchpad/monolith-report/via.tsv | tr ',' '\n' | sed 's/^ *//' | grep . \
  | sort | uniq -c | sort -rn | head -5
```

Do **not** read it off the theme table, and do not rank the `module` column: that
names a commit's largest group of monolith-listed files, which outside `backend/` is
often service code the monolith does not build.

## Coverage and freshness gate — run this before the main query

Two ways the window can betray you, both silent:

- The table retains **13 months**. A window reaching further back returns only
  what is retained, with no error and no gap, so a twelve-month request and a
  twenty-month request can produce identical rows.
- The table is rebuilt daily, and a **stalled ETL leaves it non-empty but stale**.
  A row count above zero proves nothing about the recent end of the window — the
  table can look healthy while returning no commits at all for the last two weeks.

```sql
SELECT MIN(commit_created_at)                                       AS earliest_available,
       MAX(commit_created_at)                                       AS latest_available,
       DATEDIFF('hour', MAX(commit_created_at), CURRENT_TIMESTAMP)  AS hours_stale,
       <WINDOW_START>                                               AS requested_start,
       MIN(commit_created_at) <= <WINDOW_START>                      AS window_fully_covered
FROM ANALYTICS.PROJ_ENG_SCORECARD_METRICS.ENGINEERING_COMMIT_LOCATION;
```

`hours_stale` should be well under 48 on a daily rebuild (11 when last checked).
Materially above that and the ETL has stalled: **stop**, say how stale the table
is, and do not report a window whose recent end the data does not cover. That is a
pipeline problem, not something to work around.

If `window_fully_covered` is false, **do not report the requested period.** All
three of these are required:

1. Say so in your reply to the user, naming `earliest_available` and the period
   actually covered.
2. Set the report header's date range to `earliest_available`, not the requested
   start.
3. Add a caveat bullet: _"The table retains 13 months; this covers <actual
   period>, not the <requested period> asked for."_

Never quietly shorten the window and present the result as complete.

## Validation gate

```sql
SELECT COUNT(*) AS commits,
       COUNT(DISTINCT sha) AS distinct_commits,
       COUNT_IF(module = '(unknown)' OR package = '(unknown)') AS unlocated
FROM ANALYTICS.PROJ_ENG_SCORECARD_METRICS.ENGINEERING_COMMIT_LOCATION
WHERE pod = '<POD>'
  AND commit_created_at >= <WINDOW_START>;
```

`unlocated` must be 0, and the row count of your main query must equal
`distinct_commits`. A main-query row count _above_ `distinct_commits` means the PR
join fanned out. These results gate whether there is a report at all; they do not
go in the report.

The table's own daily ETL asserts these invariants before publishing, so a
failure here points at your query rather than the data.

## Performance

The table is ~47k rows and a few MB for its whole 13-month window, so a pod over
any window is a sub-second scan. There is no need to split the window into
chunks; if a query is slow, something else is wrong.

## Freshness

Rebuilt daily. Two consequences for a report covering the last few days:

- `pr_type` and `pod` come from `ALL_PRS` and resolve a day or two behind, so the
  newest commits can read `unknown` / `Unknown`.
- The trailing week is partial.

## Snowflake traps

- **`check` is a reserved word.** Don't name a column that.
- **`QUALIFY ... OVER (...) = 1`** — the `= 1` goes outside the `OVER()` parens.
- **The Snowflake MCP endpoint 502s intermittently and has a ~60s proxy timeout.**
  Retry once or twice before concluding anything is wrong with the query.
