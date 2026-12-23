# Resolving the table a SQL file builds

A changed `.sql` file is in scope only when it builds a warehouse table or
view. A changed `.sqm` migration is in scope when it alters a replicated
MySQL table. Work out `database`, `schema` and `table_name`, then match them against
Monte Carlo's lowercase `database:schema.table` id.

## dbt models (`datascience`: `pipelines/dbt_projects/<project>/models/**`)

- **Table name:** the model file name without `.sql`, unless the model's
  `config(alias=...)` or its `.yml` sets an alias.
- **Schema:** the `+schema` for the model's folder in `dbt_project.yml`
  (for example `models/gold/etl/` maps to `etl`). The project's
  `generate_schema_name` macro uses that value as-is outside `dev`.
- **Database:** the profile's target database, usually `analytics`. Confirm
  with `search`.
- Out of scope: `tests/`, `analyses/`, `seeds/`, and `macros/`. For a changed
  macro, find the models that call it (`grep` the project) and assess those
  models instead, at most 10.

## Airflow SQL (`cdm` and `datascience`: `airflow/dags/**/sql/*.sql`)

The SQL file usually has no `CREATE` or `INSERT`. The DAG decides the target:

1. Find the operator in the DAG's `dag.py` (or sibling `.py`) whose
   `sql=` argument names this file.
2. If it passes `asset=` built from a `contract.yaml` (`CanonicalAsset`), the
   target is that file's `schema_name` and `table_name`. For example
   `entity_brand_orders/contract.yaml` builds
   `analytics:canonical_dependencies.stage_brand_orders`.
3. Otherwise read the operator's table or schema arguments.
4. If the file itself has `CREATE [OR REPLACE] TABLE|VIEW`, `INSERT INTO` or
   `MERGE INTO`, use that target.

A view operator in the same DAG (for example `CanonicalEntitiesViewOperator`)
also exposes the result as a `canonical.*` view. Include that view as a
changed object; it is often the key asset.

Out of scope: SQL under `checks/`, `check/`, or `tests/`, `*.check.sql`,
`backfills/`, `deprecated/`, `archived/`, `manual_sql/`, `sql_sandbox/`,
`examples/`, and `sql_validation/definitions/**` (these validate a table,
they do not build one).

## Codeless ETL (`datascience`: `airflow/dags/codeless_etl/<schema>/<table>/*.sql`)

Faireflow's Codeless generator builds one object per folder: the parent
folder is the schema and the folder is the table. The file stem is only the
task id, and every `.sql` in the folder writes the same object. For example
`codeless_etl/etl_risk/foo/fill.sql` builds `analytics:etl_risk.foo`.

- `-- output: view` makes it a view; `-- table_contract:` takes the target
  from that contract's `schema_name`/`table_name`.
- `-- s3_bucket:` or `-- dynamo_table(s):` writes no Snowflake table: out of
  scope.
- Files in a subfolder below `<schema>/<table>/` (for example `checks/`),
  `*.check.sql`, and `*.sql.disabled` build nothing.
- A folder with a `_processor.py` (Codeless Plus) can override the target.
  Read the processor. Known ones:
  - `proj_eng_scorecard_metrics/*`: `base.sql` builds the folder table; any
    other file builds `proj_eng_scorecard_metrics.<file stem>`.
  - `gtm/sfdc_fields_<entity>/`: files fill `gtm.stage_sfdc_fields`; assess
    `analytics:gtm.sfdc_fields_<entity>`.
  - `ads/<t>/`: files fill `ads_dependencies.stage_<t>`, exposed as the view
    `ads.<t>`; assess the view.
  - `marketing/event_*`, `marketing/attribution_channel_taxonomy`, and
    `service_analytics_engineering/event_categorization` build functions,
    not tables: out of scope.

## Metrics (`datascience`: `airflow/dags/metrics/<kind>_sql/<table>/*.sql`)

`factory.py` writes to the `scratch_metrics` schema, and the folder is the
table: `event_sql/fact_brand_orders/` builds
`analytics:scratch_metrics.fact_brand_orders`, and `entity_sql/property_*`
works the same way. `assignment_sql/assignments/` and
`assignment_sql/custom_assignments/` both fill
`scratch_metrics.raw_assignments`.

## Offline feature store (`datascience`: `packages/faire_ml_core/faire_ml_core/features/offline_feature_store/sql/<entity>_features/<f>.sql`)

Find the task YAML under
`faire_ml_core/resources/offline_feature_compute_groups/<group>/tasks/` with
`sql_file: <f>.sql`; its group must have `dag_config.enabled: true`. The
target is `analytics:feature_store.<group>_features_long`, or
`<group>_features_static` when the task has `is_static: true`. One file can
belong to more than one group; assess each.

## Backend MySQL migrations (`backend`: `**/db/migration/**/*.sqm`)

The table is the one named in the `ALTER TABLE`, `DROP TABLE` or
`RENAME TABLE` statement. Fivetran replicates MySQL tables into Snowflake,
and that copy is what has downstream lineage in Monte Carlo.

- **Monolith** (`backend/backend-database/.../db/migration/com/faire/backend/`):
  the MySQL table is `def:indigofair_prod.<table>`, and its Snowflake copy is
  usually the view `analytics:production.<table>`. Confirm it with
  `get_asset_lineage(direction="UPSTREAM", hops=1)` on that view: an upstream
  `fivetran__mysql__production__...__indigofair_prod.<table>` table means it
  is the copy. If the upstream does not match, the table is not assessed.
- **Other services** (catalogs, payments, crm, and others under
  `<service>/.../db/migration/com/faire/<service>/`): only accept a Snowflake
  table whose upstream lineage is a Fivetran MySQL table for that service
  and table. Do not match on table name alone; many service tables share
  names with unrelated Snowflake tables. If nothing qualifies, the table is
  not assessed.

Describe the downstream effect as a change to the replicated data (a column
stops being populated, changes type, or disappears), not as a query failure.
How the replica handles a dropped column depends on the Fivetran connector
settings, which this review cannot see.

## Snowflake views and tables in Terraform (`platform-configs`: `infra/terraform/data_engineering/snowflake/`)

- **`core/files/views/<database>/<schema>/<view>.sql`**: the view
  `<database>:<schema>.<view>` (for example
  `core/files/views/analytics/admin/snowpipe_traffic_2_days.sql` is
  `analytics:admin.snowpipe_traffic_2_days`).
  `views.tf` also creates a `staging_analytics` copy; assess only the
  `analytics` one.
- **`core/files/views_analytics.yaml`** lists those views by schema, and
  **`core/files/tables_analytics.yaml`** defines tables by schema with their
  columns. Removing an entry drops the view or table; removing, renaming, or
  retyping a column in `tables_analytics.yaml` is a breaking change to
  `analytics:<schema>.<table>`.
- **`kinesis_snowpipes/files/kinesis_views/*.sql`**: the target is the
  `snowflake_view` in `kinesis_snowpipes/kinesis_views.tf` whose `statement`
  reads that file (for example `v_entity_change_log.sql` is
  `analytics:kinesis.entity_change_log`). Skip the `_staging` files.
- Out of scope: masking policies (`core/files/masking_policy_*.sql`),
  `core/files/tasks/`, `core/files/udfs/`, and `databricks-infra` SQL.

## When it cannot be resolved

If you cannot tie the file to one target with the steps above, do not guess
from the file name. Treat the file as out of scope and emit no finding for it.
