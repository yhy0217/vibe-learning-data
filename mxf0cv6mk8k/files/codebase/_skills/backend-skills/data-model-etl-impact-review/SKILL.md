---
name: data-model-etl-impact-review
description: >
  Flags backend PRs that stop writing or drop a database column still read by warehouse ETLs,
  especially `canonical.*` tables, by searching data repos with `search_github_code`.
paths:
  - "**/Db*.kt"
  - "**/resources/db/**/*.sqm"
metadata:
  id: a87cfcd0-8d54-4047-a91a-3b9465270dad
  version: 2
  product_area: DATA_QUALITY
file_review_triggers:
  - "**/Db*.kt"
  - "**/*.sqm"
---

# Data Model ETL Impact Review

Backend tables are replicated into Snowflake and read by ETLs in other repos, including the
`canonical.*` tables. A PR that stops writing a column leaves it `NULL` for new rows; a PR that drops or
renames it breaks the queries. Flag either when a scheduled ETL still reads the column.

## Scope

**In scope:** the PR removes a write path for a column that exists on the base branch:

| Change in the diff                                                                                    | Effect in the warehouse                    |
| ----------------------------------------------------------------------------------------------------- | ------------------------------------------ |
| `@Column` property deleted from a `Db*` entity while the DB column stays                              | New rows are `NULL`                        |
| `@Column` property deleted from an abstract `Db*` base class                                          | Every entity extending it stops writing it |
| Every production assignment to a column property removed (setters, factory/`create()` params, `copy`) | New rows are `NULL`                        |
| Property made `@Transient`, or `@Column(insertable = false, updatable = false)` added                 | New rows are `NULL`                        |
| `@Column(name = ...)` changed so the property writes a different column                               | The old column is `NULL` for new rows      |
| `.sqm` with `DROP COLUMN`, `RENAME COLUMN`, `CHANGE COLUMN old new`, `DROP TABLE`, or `RENAME TABLE`  | Column or table disappears; readers fail   |

**Out of scope, post nothing:**

- Added columns, tables, or indexes; type widenings; nullability relaxations.
- Read-path-only changes (queries, `@Formula`, join mappings, code that stops reading a column).
- Writes that moved: another production writer still sets the column (Step 2).
- Columns or tables created by this PR.
- Changes to the values written (new enum values, different units).
- Rollback/deserialization safety (`backwards-compat-review`) and migration conventions
  (`database-migrations`).

## Hard gate for posting

Post only if you can name all four:

1. **The column**: physical `table.column`.
2. **The write that stops**: the diff line that removes the property, its last writer, or drops the column.
3. **A live consumer**: a non-test ETL file in a data repo that you saw, via `search_github_code`,
   reference both that table and that column.
4. **What breaks**: the table or job the consumer produces, and whether it reads `NULL`s or fails.

Otherwise post nothing. Never post "verify downstream pipelines" without a confirmed consumer.

## Review procedure

### Step 1: List candidate columns

For each column the PR removes or stops writing, derive the physical names:

- **Column**: `@Column(name = "...")` if set; otherwise lowerCamel → snake_case (`fooBarToken` →
  `foo_bar_token`). Check the service's `*.sqm` baseline `CREATE TABLE` when acronyms or digits make
  the conversion ambiguous.
- **Table**: `@Table(name = "...")` / `@Entity(name = "...")`. For an abstract base class (e.g.
  `@MappedSuperclass`), use the table of every concrete subclass (`rg --type kotlin '\b<ClassName>\('`).
- **Schema**: do not rely on it. The monolith replicates as `production.<table>`, services under their
  own schema, sometimes prefixed `analytics.`. Search by table and column name.

### Step 2: Confirm the write stops

Only needed when assignments were removed. Search the PR head for other production writers:

```bash
rg -n --type kotlin '\.<propertyName>\s*=[^=]|\b<propertyName>\s*=' -g '!**/src/test/**' \
  -g '!**/src/integrationTest/**' -g '!**/src/componentTest/**' -g '!**/src/testFixtures/**'
```

If another production writer still sets it, drop the candidate.

### Step 3: Search the data repos

One `github-remote:search_github_code` query per repo, with text match fragments:

```text
repo:Faire/datascience <column_name>
repo:Faire/cdm <column_name>
repo:Faire/fdp <column_name>
```

- **Generic column names** (`status`, `token`, `name`, `created_at`, ...): search the table name
  instead and keep only files that also contain the column.
- **Dropped or renamed table**: search the table name.
- Also search the camelCase property name in each repo.
- `incomplete_results: true` with zero items, or an access error, means the repo was **not searched**.
  Retry once; if it still fails, continue with the other repos and record it as unsearched.

### Step 4: Keep only live ETL consumers

Keep hits in scheduled ETL or transformation code:

- `Faire/cdm`: `airflow/dags/**`, `airflow/include/**`
- `Faire/datascience`: `airflow/dags/**`, `pipelines/dags/**`, `stream-processing/**`, `apps/**`,
  `packages/**`, `ml-models/**`, `sagemaker-models/**`
- `Faire/fdp`: any non-test DAG, SQL, or transformation source

Discard hits in tests, mocks, and fixtures (`**/tests/**`, `**/test_*.py`, `**/*_test.py`,
`**/mocks/**`, `**/ci_tests/**`); docs and catalog metadata (`*.md`, `docs/**`,
`**/context_registry/**`); scratch code (`analysis/**`, `_to_delete/**`, `**/_temp/**`,
`**/personal/**`); and lines where the column only appears in a comment.

### Step 5: Confirm the file reads this table

Confirm each kept file also references the table, from the match fragments or with a narrowing query.
`path:` matches a directory prefix, so pair it with `filename:`:

```text
repo:<repo> path:<directory of the hit> filename:<basename of the hit> <table_name>
```

Discard files that do not reference the table.

### Step 6: Trace canonical impact

For each consumer outside `cdm/airflow/dags/canonical/**`:

1. Find its output table (`schema_name` + `table_name` in a sibling `contract.yaml`, or the
   `create or replace` / `insert into` target).
2. Search `repo:Faire/cdm path:airflow/dags/canonical <output_table_name>`.
3. If found, name the canonical table in the finding. If `Faire/cdm` was unsearched, say the canonical
   hop could not be checked.

### Step 7: Find owners

Search the consumer's DAG directory for `default_task_owner` / `owner=` in `dag.py` or
`owning_department` in `contract.yaml` (`repo:<repo> path:<dag dir> default_task_owner`). If none is
found, name the directory and point to `#data-help`.

## Output format

One finding per column, anchored to the diff line that removes the write or drops the column, listing
every confirmed consumer.

| Situation                                                             | `severity` | `confidence` |
| --------------------------------------------------------------------- | ---------- | ------------ |
| A `canonical.*` table reads the column directly or one hop downstream | 0.9        | 0.8–0.95     |
| Another scheduled ETL reads the column                                | 0.75       | 0.75–0.9     |
| Generic column name, table match confirmed from fragments only        | 0.75       | 0.6          |

```markdown
**Downstream ETL still reads `<table>.<column>`**

This PR <removes the `@Column` / removes the last writer in `<File.kt>` / drops the column>, so
<new rows replicate with `NULL` / queries on the column fail>. These scheduled transformations still
read it:

- `Faire/<repo>`: `<path>` builds `<output_table>`, which feeds `canonical.<table>` via `<cdm path>` (owner: `<owner>`)
- `Faire/<repo>`: `<path>` builds `<output_table>` (owner: `<owner>`)

<If a repo was unsearched: "`Faire/<repo>` could not be searched.">

Migrate these consumers to <the replacement column/table> and deploy them before merging, or keep
writing `<column>` until they are migrated. Coordinate with the owners above in `#data-help`.
```

## Rules

- List only consumers returned by `search_github_code` in this review, with repo and path.
- One finding per column per PR, on the backend diff.
- Consumers that a linked companion PR is migrating still count until that PR merges; name it as the
  fix to land first.
- If Steps 4 and 5 discard every hit, post nothing.
