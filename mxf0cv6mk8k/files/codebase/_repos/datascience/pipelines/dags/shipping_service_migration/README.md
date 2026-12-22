# shipping_service_migration validation DAGs

Product-team tutorial: [`.agents/skills/airflow-migration-table-validation/TUTORIAL.md`](../../../.agents/skills/airflow-migration-table-validation/TUTORIAL.md)

Source write-up: [Validation DAGs (MySQL ↔ CRDB parity)](https://app.notion.com/p/faire/Validation-DAGs-MySQL-CRDB-parity-3ab2efb5c25a814c90e7dfe402422aa5)

Generated from skill: `.agents/skills/airflow-migration-table-validation/`

- First table (`shipment_trackers`): version 3, revision `58a031e1f866ba1ccd36df1aec58ba70feb9d761`
- Remaining DMS tables (this folder's later tables): version 8, revision `dcd8b879039d664c0d8a623b54c31a72d56b91c2`
  https://github.com/Faire/datascience/blob/dcd8b879039d664c0d8a623b54c31a72d56b91c2/.agents/skills/airflow-migration-table-validation/SKILL.md
- Fill-SQL comments (shared UNION / window / peer-lag / `stale_db` text): version 15 — see [FILL_SQL.md](FILL_SQL.md)

Compares MySQL monolith (`production`) vs Shipping CRDB (`shipping`) replicas in Snowflake during the Shipping CRDB migration.

Four thin DAG modules call `utils/dag_factory.build_shipping_migration_validation_dag`, which loops `TABLES` (loaded from `tables_config.yaml` by `utils/tables_config.py`) and builds a TaskGroup per table. Add a table by adding an entry to `tables_config.yaml` with its `join_key`; it runs on the generic `sql/fill_mismatch.sql`. Only a table whose behaviour the config flags do not cover needs its own `sql/fill_{table}.sql` (set as `fill_sql`) and SQL unit tests. Do **not** add more DAG files.

Owner: `darius.rezaei` (Value / Shipping). Alerts: `#pod-value-platform-alerts` (opt-in via `alert_on_failure`; only `production_shipping_data_mismatch` and `backfill_production_shipping_data_mismatch` opt in, with `alert_on_failure=IS_PRODUCTION`, so only the production deployment sends them). Scheduled `delay_hours: 4` (backfill `4`); `overlap_hours: 8` (backfill `0`). Weekly backfill uses the same zero-tolerance check as the 4-hour DAGs (against `backfill_*` row-count tables); a failed check does not block CSV unload.

**Lag guard:** documented in [FILL_SQL.md](FILL_SQL.md). Each UNION half windows on one side’s `updated_at`, and also requires the peer row (when present) to be older than `end - delay_hours`. A peer with a NULL timestamp does not suppress the mismatch, and the weekly backfill also compares rows whose own timestamp is NULL (skill version 17).

**Schema source:** CRDB Fivetran Glue `create_table` on connector `repeater_agriculture` (`fivetran__cockroachdb__prerelease__shipping_`, 2026-08-28). Compare lists are the CRDB column set (minus `_fivetran_*` and the special-case exclusions below). Snowflake `DESC TABLE` intersection with `production.<table>` was **not** run in the generating environment — drop MySQL-only columns if they fail at runtime.

**Enablement:** merging this repo does **not** turn the schedule on. Product enables DAGs in Astronomer STAGING first, then PROD, and should not enable a production table until Fivetran has finished that table’s initial CRDB sync.

**Staging note:** `staging_analytics.shipping.<table>` must exist (and be authorized) before enabling the staging / backfill-staging DAGs. Until then, keep those DAGs paused.

## Shared files

| File | Role |
|------|------|
| tables_config.yaml | Tables validated by every DAG: per-table `exclude_columns` (with reasons), `casts`, optional `full_scan` |
| utils/tables_config.py | Loads and validates `tables_config.yaml`; exposes `TABLES`, `GLOBAL_EXCLUDE_COLUMNS`, `DEFAULT_TYPE_CASTS` |
| utils/fill_template.py | Parse-time tokens for the generic fill SQL: join key, window column and the code-owned `stale_db` fragments |
| utils/compare_columns.py | Pure logic: compared / one-sided columns, casts, `object_construct` expressions |
| utils/compare_column_tasks.py | `build_compare_columns` (`DESCRIBE TABLE` on both replicas) and `report_schema_drift` (the `check_schema_drift` task) callables |
| utils/dag_factory.py | Shared DAG builder (TaskGroups, operators, params) |
| sql/create_table_data_mismatches.sql | Audit DDL for `{env}_shipping_data_mismatches` |
| sql/create_table_data_mismatch_row_counts.sql | Audit DDL for `{env}_shipping_data_mismatch_row_counts` |
| sql/fill_mismatch.sql | Generic mismatch fill SQL used by every table without a `fill_sql` override |
| sql/fill_shipments.sql, sql/fill_pickup_supported_postal_codes.sql | The two tables with their own fill SQL |
| sql/fill_row_count.sql | Aggregates mismatch rows per run |
| sql/check.sql | Zero-tolerance threshold check |
| FILL_SQL.md | Shared fill-SQL UNION / window / peer-lag explanation — the fill SQL comments link here |

## DAGs

| Variant | File | DAG ID |
|---------|------|--------|
| Production | production_shipping_data_validation_dag.py | production_shipping_data_mismatch |
| Staging | staging_shipping_data_validation_dag.py | staging_shipping_data_mismatch |
| Backfill prod | backfill_production_shipping_data_validation_dag.py | backfill_production_shipping_data_mismatch |
| Backfill staging | backfill_staging_shipping_data_validation_dag.py | backfill_staging_shipping_data_mismatch |

Backfill DAGs compare with `delay_hours: 4` / `overlap_hours: 0` and, after each table's mismatch insert, publish that run's stale-CRDB ids as CSVs. They run **weekly (Monday 00:00 UTC)** with `catchup=False` and **full-scan** from baked `2000-01-01` through `end - 4 hours`. `ds` is the CSV filename stamp (UTC now, second precision), not interval end. After `{table}.insert_mismatch_data`, `{table}.insert_mismatch_row_count` → `{table}.validate_if_over_threshold` fails on any mismatches for that `ds` (same zero-tolerance check as the 4h DAGs, against `backfill_*` row-count tables); only `backfill_production_shipping_data_mismatch` on the production deployment Slack-alerts on that failure. The check runs beside snapshot/unload so a failed check does not block publishing. Scheduled 4h mismatch DAGs stay windowed and only run the check; they publish no CSVs.

## Manual-run params

| Param | Default | Purpose |
|-------|---------|---------|
| `start_override` | unset | **4h DAG only.** Override window start and `ds`. Not registered on weekly backfill (scan lower bound is baked `2000-01-01`). |
| `end_override` | unset | Override window end. On weekly backfill this is the as-of upper bound only (not `ds`). ISO timestamps only. |
| `tables` | unset (all) | **Manual / adhoc only.** Limit to a subset: `"shipment_trackers"`, `"a,b"`, or `["a","b"]`. Ignored on scheduled runs so the schedule always checks every table in `TABLES`. |

On non-scheduled runs, unselected tables are short-circuited (`{table}.should_run` → skip downstream).

## Compared columns

[tables_config.yaml](tables_config.yaml) holds the inputs for every table: excluded columns (with reasons) and casts. Every column both replicas have is compared unless it is excluded; there is no opt-in list.

Each table's TaskGroup runs `build_compare_columns` before `insert_mismatch_data`. It describes `production.<table>` and `shipping.<table>` and compares the columns both replicas have, minus the excluded ones. Column drift (a non-excluded column on one replica only) fails `check_schema_drift` on every run until fixed (a Slack alert only for the production DAGs on the production deployment), and the table's row comparison and Backfila CSVs do not run until it passes. This blocking is a deliberate tradeoff: while drift is open the table gets no row-level validation and no drift CSV, in exchange for never asserting on, or repairing from, a schema we haven't vetted. Excluding the column (with a reason) unblocks the table and records that the drift was acknowledged. Details and how to add an exclude or cast: [FILL_SQL.md](FILL_SQL.md#compared-columns).

```yaml
tables:
  # Compare everything both replicas have.
  fulfillment_centers: {}

  # Exclude columns that legitimately differ, with the reason (required).
  fulfillment_credentials:
    exclude_columns:
      ACCESS_TOKEN: Encrypted with a random IV on every write, so equal plaintext is stored differently in MySQL and CRDB; not a drift signal

  # A one-off cast for a column whose type differs between the replicas.
  physical_measurements:
    casts:
      LENGTH: number(10,4)
```

Type-driven casts (timestamps to `timestamp_ntz`, booleans to `boolean`) live under `defaults.type_casts` and apply to every table. Comparison direction, join keys and window rules (for example flagging only MySQL-behind-CRDB rows) stay in each table's fill SQL.

Before onboarding a table, run `describe table analytics.production.<table>` and `describe table analytics.shipping.<table>` to spot one-sided columns.

## Generic fill SQL

`sql/fill_mismatch.sql` is the single mismatch query for 25 of the 27 tables. Per table, `tables_config.yaml` sets `join_key` (`id` or `token`), `time_column` (default `updated_at`) and two flags: `version_labels: false` stops `VERSION` from labelling `stale_db` (append-only tables and tables whose `stale_db` only marks a missing key), and `ignore_stale_target: true` stops rows where CRDB is merely behind MySQL from being flagged (one-directional tables). The SQL fragments those flags select are constants in `utils/fill_template.py`, never read from configuration; only validated lower snake_case identifiers are pasted into the SQL. `build_compare_columns` fails the table's run if the join key or window column is missing on either replica. `shipments` (equal-`VERSION` exception) and `pickup_supported_postal_codes` (full scan, one-directional, no window) keep their own files via `fill_sql`. `TOKEN_EXPORT_TABLES` is derived from `join_key: token`.

## Tables

| Table | Fill SQL | Tests | Join key | Notes |
|-------|----------|-------|----------|-------|
| shipment_trackers | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_shipment_trackers.py | `id` | Token still nullable. MySQL-only `SHIPMENT_TRACKER` is excluded. |
| shipments | sql/fill_shipments.sql | pipelines/sql_tests/shipping_service_migration/test_fill_shipments.py | `id` | Full CRDB payload. Equal-`VERSION` exception: CRDB `DELIVERED` (with `DELIVERED_AT`) against a not-delivered MySQL row labels `'source'` (see [FILL_SQL.md](FILL_SQL.md)). |
| easy_post_end_shipper | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_shipment_trackers.py (template matrix) | `id` | `user_token` / `address_token` are FKs, not the PK. |
| brand_shipping_address_ups_dap_carrier_account | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_shipment_trackers.py (template matrix) | `id` | No own token as `@Id`. |
| ups_dap_carrier_account_blacklist_addresses | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_shipment_trackers.py (template matrix) | `id` | `brand_token` / `address_token` are FKs. |
| fulfillment_sync_settings | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_fulfillment_centers.py (template matrix) | `token` | `@Id` NOT NULL. Unique business key `config_type`. |
| fulfillment_credentials | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_fulfillment_centers.py (template matrix) | `token` | `@Id` NOT NULL. `ACCESS_TOKEN` / `REFRESH_TOKEN` excluded: stored as AES-GCM JWE with a random IV per write, so the ciphertext differs between MySQL and CRDB even when the plaintext is equal (243 of 246 matched rows differ; 42 of 42 recently updated). |
| easy_post_shipments | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_easy_post_shipments.py | `id` | `stale_db` has no `VERSION` branch: it is only labeled for a missing PK. `VERSION` and `SOURCE_VERSION` are compared as payload. MySQL-only `BRAND_ORDER_ID` and `SELECTED_EASY_POST_RATE_ID` excluded. `shipment_id` is the external EasyPost id. |
| shipment_document_batches | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_shipment_trackers.py (template matrix) | `id` | Token exists but is not `@Id`. MySQL-only `BRAND_ORDER_ID` excluded. |
| shipment_documents | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_shipment_trackers.py (template matrix) | `id` | `#FILE_PATH` excluded (hashed on CRDB). |
| shipment_physical_measurements | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_shipment_trackers.py (template matrix) | `id` | Join entity; not tokenized. |
| shipment_document_uploads | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_shipment_trackers.py (template matrix) | `id` | No own token type. |
| ship_with_faire_margin_discounts | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_shipment_trackers.py (template matrix) | `id` | Unique business key (`api_vendor`, `api_vendor_order_id`, `provider`, `service`). |
| physical_measurements | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_physical_measurements.py | `id` | `casts` `LENGTH`/`WIDTH`/`HEIGHT`/`WEIGHT` to `number(10,4)` (MySQL `double(10,4)` vs CRDB `FLOAT8`). One-directional: CRDB-behind-MySQL rows (`stale_db = 'target'` — missing on CRDB, or lesser CRDB `VERSION`) are not flagged, since only Shipping writes replicate to CRDB; MySQL-behind and unlabeled (`NULL`) diffs still alert. The drift export therefore publishes no ids for this table. |
| fulfillment_product_vendor_matches | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_fulfillment_centers.py (template matrix) | `token` | CRDB pkey; DDL from `#cockroachdb_faire` 2026-08-25. |
| fulfillment_requests | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_fulfillment_centers.py (template matrix) | `token` | `@Id` NOT NULL. |
| fulfillment_request_items | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_fulfillment_centers.py (template matrix) | `token` | `@Id` NOT NULL. |
| fulfillment_shipments | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_fulfillment_centers.py (template matrix) | `token` | `@Id` NOT NULL; Fivetran `primary_key_clause: token`. |
| fulfillment_shipment_items | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_fulfillment_centers.py (template matrix) | `token` | `@Id` NOT NULL. |
| fulfillment_centers | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_fulfillment_centers.py | `token` | `@Id` NOT NULL; no numeric `id` column exists. Unique business key (`fulfillment_vendor`, `external_fulfillment_center_id`). |
| fulfillment_inbound_shipments | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_fulfillment_centers.py (template matrix) | `token` | `@Id` NOT NULL; no numeric `id` column exists. |
| fulfillment_inbound_shipment_containers | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_fulfillment_centers.py (template matrix) | `token` | `@Id` NOT NULL; no numeric `id` column exists. |
| fulfillment_inbound_shipment_items | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_fulfillment_centers.py (template matrix) | `token` | `@Id` NOT NULL; no numeric `id` column exists. |
| fulfillment_inbound_shipment_status_changes | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_fulfillment_inbound_shipment_status_changes.py | `token` | Append-only event log — no `VERSION`, no `UPDATED_AT`. Windows on `CREATED_AT` instead; `stale_db` is only labeled for a missing PK. |
| scheduled_pickups | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_shipment_trackers.py (template matrix) | `id` | CRDB `token` NOT NULL, MySQL nullability unconfirmed, so join on `id`. MySQL-only `ADDRESS_ID`, `BRAND_ID`, `CHARGED_BRAND_ORDER_TOKEN`, `RETAILER_ID`, `SHIPMENT_ID`, `SOURCE_VERSION` excluded. |
| scheduled_pickup_shipments | sql/fill_mismatch.sql | pipelines/sql_tests/shipping_service_migration/test_fill_shipment_trackers.py (template matrix) | `id` | MySQL-only `SHIPMENT_ID` excluded. |
| pickup_supported_postal_codes | sql/fill_pickup_supported_postal_codes.sql | pipelines/sql_tests/shipping_service_migration/test_fill_pickup_supported_postal_codes.py | `token` | Static reference data (one-time DMS copy, no prod write paths). No `VERSION` or timestamps on CRDB, so `full_scan: true` in `tables_config.yaml`: every run compares the whole table with no window or delay. One-directional MySQL -> CRDB: rows only on CRDB (`stale_db = 'source'`) are not flagged, and there is no reverse join. Missing-on-CRDB (`'target'`) and payload diffs alert. MySQL-only `ID` and shipping-only `SOURCE_VERSION` excluded. Reverse of `physical_measurements`. |

All tables exclude `_FIVETRAN_DELETED` and `_FIVETRAN_SYNCED` (`defaults.exclude_columns`). Every other exclusion, with its reason, is in `tables_config.yaml`.

`stale_db` uses `VERSION` only (never `SOURCE_VERSION` or `UPDATED_AT`). TOKEN-PK tables join on `token`; ID-PK tables join on `id` even when a `token` column is also compared.

Not in this folder:

- `brand_swf_status_snapshots` — used only by the monolith, not part of the CRDB migration scope (confirmed in `#cockroachdb_faire`, 2026-09-11; not planned to be DMS'ed).
- `brand_milestones`, `ship_with_faire_available_services_overrides`, `third_party_billing_profiles` — these three replicate monolith -> shipping (opposite direction from every other table here) and their `DbEntity`s still carry the `*MigratingEntity` marker pending CRDB replication listeners (Linear `VALP-483`/`VALP-484`/`VALP-485`, blocked on `VALP-480`/`VALP-368`/`VALP-268`). Hold off validating them until the listeners are live and the marker is dropped (Slack thread, Serhii Holubiev / Ben Klassen, 2026-09-15).

## Audit tables (shared per env)

- `analytics.etl.production_shipping_data_mismatches`
- `analytics.etl.production_shipping_data_mismatch_row_counts`
- `staging_analytics.etl.staging_shipping_data_mismatches`
- `staging_analytics.etl.staging_shipping_data_mismatch_row_counts`
- `analytics.etl.backfill_production_shipping_data_mismatches`
- `analytics.etl.backfill_production_shipping_data_mismatch_row_counts`
- `staging_analytics.etl.backfill_staging_shipping_data_mismatches`
- `staging_analytics.etl.backfill_staging_shipping_data_mismatch_row_counts`
- `analytics.etl.shipping_crdb_drift_ids` (per-table stale-CRDB snapshot used by backfill CSV unload)
- `analytics.etl.shipping_mysql_drift_ids` (per-table stale-MySQL snapshot used by backfill CSV unload)

## Drift export (Backfila CSVs)

Publishes **stale-CRDB primary keys** (missing on CRDB, or CRDB `VERSION` lesser than MySQL) as uncompressed CSVs for shipping Backfila (`S3FileLinesBackfill`). Shipping does not query Snowflake; operators pass the object key as `csvFileName`.

**Publisher is the backfill mismatch DAG** (`backfill_{env}_shipping_data_mismatch`, weekly Monday 00:00 UTC). Each run full-scans from `2000-01-01` through `end - 4 hours` and writes `ds` as the CSV filename stamp from `set_export_timestamp` (UTC `yyyyMMddHHmmss`, stored as `TIMESTAMP_NTZ`). The 4h delay keeps in-flight replica rows out of the Backfila CSV. After `{table}.insert_mismatch_data`, that TaskGroup snapshots this run's `stale_db = 'target'` rows into `etl.shipping_crdb_drift_ids` for that table only, then unloads the CSV. The same insert fans out to `{table}.insert_mismatch_row_count` → `{table}.validate_if_over_threshold`, which fails when that `ds` has any mismatches (Slack-alerting only for `backfill_production_shipping_data_mismatch` on the production deployment) and does not block unload. The CSV is the currently-stale set as of that `ds`. Prior backfill runs are not re-exported: a healed id that is absent from this `ds` is not published. A missed week is recovered by the next successful scan, or by Trigger DAG with `end_override`. Same-interval reruns get a new stamp and a new object key so an in-flight Backfila job keeps its file. Query: [`sql/fill_shipping_crdb_drift_ids_for_run.sql`](sql/fill_shipping_crdb_drift_ids_for_run.sql).

The same TaskGroup also snapshots this run's stale-MySQL rows into `etl.shipping_mysql_drift_ids` (`{table}.snapshot_mysql_drift_ids`) and unloads them as `shipping-source-drift-{yyyyMMddHHmmss}-{table}.csv` (`{table}.unload_mysql_drift_to_s3`) for shipping `BackfillMysqlDriftIdList`, which copies the CRDB row onto MySQL. Query: [`sql/fill_shipping_mysql_drift_ids_for_run.sql`](sql/fill_shipping_mysql_drift_ids_for_run.sql).

There is no standalone export DAG.

**Keep rule (stale CRDB, `shipping-target-drift`):** `stale_db = 'target'` (target/CRDB missing, or target `VERSION` is lesser than source/MySQL). Source-stale rows (`'source'`) and unlabeled diffs (`NULL`) are dropped. `fulfillment_credentials` payload diffs are also dropped because Backfila copies the full MySQL row, including `ACCESS_TOKEN` / `REFRESH_TOKEN`, which mismatch compare excludes because their ciphertext differs between replicas by design (random IV per write); missing credential rows still export.

**Keep rule (stale MySQL, `shipping-source-drift`):** `stale_db = 'source'` (source/MySQL missing, or source `VERSION` is lesser than target/CRDB). Identifiers also labeled `'target'` in the same `ds` and unlabeled diffs are dropped. `fulfillment_credentials` payload diffs are dropped for the same reason as above; credential rows missing on MySQL still export. Run Backfila with `overwriteEqualVersions=true` for equal-`VERSION` rows such as the shipments `DELIVERED` exception.

**S3 contract** (filename at bucket root, no gzip, no header, one PK per line):

| Env | Bucket |
|-----|--------|
| Production Airflow + production DAG | `s3://faire-us-east-1-production-datascience` |
| Staging DAG, or any non-production Airflow | `s3://faire-us-east-1-staging-datascience` |

Key: `shipping-target-drift-{yyyyMMddHHmmss}-{table}.csv` — UTC timestamp with no timezone suffix; `{table}` is the exact SQL table name and the last path segment before `.csv`. That stamp is also mismatch `ds` (not truncated to a date or interval end). Same-interval reruns get a new timestamp and a new object key.

**Primary key in the file:** the mismatch `identifier`. That is signed decimal MySQL `id` for id-PK tables. Token-PK tables (`fulfillment_product_vendor_matches`, `fulfillment_centers`, `fulfillment_inbound_shipments`, `fulfillment_inbound_shipment_containers`, `fulfillment_inbound_shipment_items`, `fulfillment_inbound_shipment_status_changes`, `pickup_supported_postal_codes`) emit the Hibernate `token` — Snowflake `production.<table>` has no numeric `id` for those.

**Manual `tables` param:** same table names as the validation DAGs. Limits which TaskGroups (mismatch + snapshot + unload) run on non-scheduled runs.

Two CSVs (stale CRDB and stale MySQL) per entry in `tables_config.TABLES`. Tests: `pipelines/sql_tests/shipping_service_migration/test_shipping_drift_export.py`.
