# Fill SQL pattern

Shared mismatch-detection pattern for `sql/fill_mismatch.sql` and the two per-table overrides (`shipments`, `pickup_supported_postal_codes`) in this folder. Fill SQL comments link here. Join key, window column, the `version_labels` / `ignore_stale_target` flags, excluded columns and casts are per-table settings in `tables_config.yaml`.

How to *write* fill SQL: [`.agents/skills/airflow-migration-table-validation/references/fill-sql-customization.md`](../../../.agents/skills/airflow-migration-table-validation/references/fill-sql-customization.md).

## Two-part UNION

Each fill SQL compares the source replica (`production`, MySQL monolith) to the target replica (`shipping`, CRDB) and flags rows that differ or exist on only one side.

| Part | Join direction | Catches |
|------|----------------|---------|
| 1 | source `LEFT JOIN` target on PK | Rows missing or diverging on CRDB |
| 2 | target `LEFT JOIN` source on PK | Rows missing from MySQL |

Both parts produce `table_name`, `identifier`, `source_row`, `service_row`, `stale_db`, `ds`.

`stale_db` is **which replica is stale**, independent of which UNION arm fired:

| `stale_db` | Meaning |
|------------|---------|
| `'target'` | Target row is missing, or both rows exist and target `VERSION` is lesser |
| `'source'` | Source row is missing, or both rows exist and source `VERSION` is lesser |
| `NULL` | Both rows exist and `VERSION` is equal, absent, or unusable (payload-only, timestamp-only, or otherwise unlabeled) |

Four sibling `WHEN` branches (no inner `CASE`). Equal or unusable `VERSION` falls through to `NULL`:

```sql
CASE
    WHEN tgt.<pk> IS NULL THEN 'target'
    WHEN src.<pk> IS NULL THEN 'source'
    WHEN src.VERSION IS NOT NULL AND tgt.VERSION IS NOT NULL
        AND tgt.VERSION < src.VERSION THEN 'target'
    WHEN src.VERSION IS NOT NULL AND tgt.VERSION IS NOT NULL
        AND src.VERSION < tgt.VERSION THEN 'source'
END
```

In this folder, source is MySQL (`production`) and target is Shipping CRDB (`shipping`). Table-specific `WHEN` branches go before the generic `VERSION` branches. `shipments` has one equal-`VERSION` exception: a CRDB row in terminal `DELIVERED` (with `DELIVERED_AT`) against a MySQL row that is not delivered labels `'source'`. `SOURCE_VERSION` and `UPDATED_AT` are never staleness clocks. `UPDATED_AT` still belongs in `object_construct`, so timestamp-only diffs alert with a null `stale_db` for human review and are not hole-filled. Hole-fill publishes `stale_db = 'target'` (stale CRDB) and `stale_db = 'source'` (stale MySQL) as separate CSVs. If the same identifier is labeled both `'target'` and `'source'` in one `ds`, prefer `'target'`.

The same `(table_name, identifier, ds)` can appear **twice** when both replicas updated in-window. Both rows get the same `stale_db` (computed from the snapshots, not the driving arm).

A row is a mismatch when `source_row IS DISTINCT FROM service_row`. That comparison is the source of truth. `delay_hours` only suppresses transient replication lag; it does not change what counts as a mismatch.

Aliases: `src` = source / monolith, `tgt` = target / migrated service. Part 2 reverses `FROM` / `JOIN` but keeps those output semantics.

## Time window

Applied on `updated_at` (or `created_at` for append-only tables) in both UNION halves. On-disk fill SQL uses `__DS_EXPR__` (the `ds` column) and `__WINDOW_START_EXPR__` (the lower bound). The factory bakes those when the DAG is parsed:

| DAG | `ds` (`__DS_EXPR__`) | Lower bound (`__WINDOW_START_EXPR__`) | Window |
|-----|----------------------|---------------------------------------|--------|
| Scheduled 4h | `start_override` or `data_interval_start` | same as `ds` | `[start - delay - overlap, end - delay)` |
| Weekly backfill | CSV filename stamp (`set_export_timestamp`, UTC `yyyyMMddHHmmss` as `TIMESTAMP_NTZ`) | baked `2000-01-01` | `[2000-01-01 - delay, end - delay)` |

A scheduled Monday run full-scans through `end - 4 hours` (this Monday 00:00 UTC minus 4 hours). `ds` is the Backfila object-key stamp (UTC now, second precision), not interval end and not `end - delay`. Same-interval reruns get a new stamp, a new object key, and a new amend slice — files from an in-flight Backfila job are not overwritten. Weekly backfill does not register `start_override`; the scan lower bound is baked. `end_override` still caps the upper bound (not `ds`). Rows whose driving `updated_at` (or `created_at`) is NULL never fall inside a 4h window, so only the weekly backfill compares them: each half's window is `(__INCLUDE_NULL_TIME__ AND time IS NULL) OR (time < end - delay AND time >= start)`, with the token baked `TRUE` on backfill and `FALSE` on the 4h DAGs. Without it, a NULL-timestamp row whose peer is missing (or also NULL) would never be compared. These rows can therefore reach the Backfila CSV when labeled `stale_db = 'target'`.

| Setting | Scheduled | Backfill | Purpose |
|---------|-----------|----------|---------|
| delay | 4 hours | 4 hours | Exclude rows updated too recently — absorbs binlog/replica lag and GER delay |
| overlap | 8 hours | 0 | Re-check a buffer of rows from prior runs so late-landing replica rows are not missed |

Those hours are substituted into fill SQL when the DAG is parsed (`__DELAY_HOURS__` / `__OVERLAP_HOURS__`). The two compared-column expressions (`__SOURCE_ROW_EXPR__` / `__TARGET_ROW_EXPR__`) are baked into a Jinja `ti.xcom_pull` of the table's `build_compare_columns` task. They are not Trigger DAG params: production has `dag_run_conf_overrides_params` on, so a conf value would otherwise rewrite the interval literals. The compared table name, backfill `ds` expression, and backfill scan start are baked the same way (`__TABLE_NAME__` / `__DS_EXPR__` / `__WINDOW_START_EXPR__`). Weekly `ds` is the filename stamp via `ti.xcom_pull` / `filename_ts_to_ds`, not a conf param.

On the 4h DAG, window bounds use the run's `data_interval` by default. A manual run may override either bound via `start_override` / `end_override` (ISO timestamps only, via the DAG `sql_ts` filter). When unset they fall back to the data interval, so scheduled 4h runs are unaffected. Weekly backfill only exposes `end_override`.

The window column does not change which columns are compared; `CREATED_AT`, `UPDATED_AT` and `VERSION` must be compared whenever both replicas have them (see [Compared columns](#compared-columns)).

## Peer timestamp guard

Each UNION half windows on the **driving** side's timestamp. Also require the **peer** row (when present) to be older than `end - delay_hours`:

- Part 1: `tgt.pk IS NULL OR tgt.updated_at IS NULL OR tgt.updated_at < end - delay`
- Part 2: `src.pk IS NULL OR src.updated_at IS NULL OR src.updated_at < end - delay`

Without this, an in-window stale replica can join a brand-new update on the other side (still inside replication lag) and false-alert. Missing peers (`pk IS NULL`) must still be flagged — do **not** put the peer in the lower-bound / overlap window.

A peer whose window column is NULL is **not** too fresh — it must not suppress the mismatch. `NULL < cutoff` is unknown in SQL, so without the explicit `IS NULL` branch such a pair would never be flagged by either half or by the weekly backfill. Both directions of the guard and both NULL branches have their own SQL test cases.

## Compared columns

Fill SQL does not list columns. `__SOURCE_ROW_EXPR__` and `__TARGET_ROW_EXPR__` are `object_construct(...)` expressions rendered at run time: the table's `build_compare_columns` task runs `DESCRIBE TABLE <database>.production.<table>` and `DESCRIBE TABLE <database>.shipping.<table>`, takes the columns both replicas have, and builds the lists. [tables_config.yaml](tables_config.yaml), loaded and validated by `tables_config.py`, does not list the compared columns; it only says what to exclude and how to cast.

Every column the two replicas **both** have is compared, minus `defaults.exclude_columns` and the table's `exclude_columns`; there is no opt-in list. A column added to both replicas is compared on the next run with no code change. Every exclude has a required reason. Matching is case-insensitive, and an exclude that matches no column on either replica only logs a warning.

Casts, so MySQL/CRDB type differences do not look like data mismatches:

- `defaults.type_casts` maps a declared type to a cast (`TIMESTAMP_LTZ: timestamp_ntz`, `BOOLEAN: boolean`). A key is a plain type name without precision; there is no pattern matching and no per-table override. Types with no entry are not cast.
- A table's `casts` maps a column to its cast (`LENGTH: number(10,4)`) and wins over the type rules. It applies to both replicas. Casts must be plain types; expressions are rejected.
- A wrong or missing cast mismatches every row for that column: fix it in the YAML. `build_compare_columns` logs a warning naming compared columns whose declared types differ and that no cast reconciles (for example `NUMBER(10,4)` vs `FLOAT`), to make the culprit easy to find. It is a log line, not an alert.

Other behaviour:

- `CREATED_AT`, `UPDATED_AT` and `VERSION` must be compared whenever both replicas have them, because `stale_db` and the window depend on them. Excluding one fails `build_compare_columns`. A table that lacks one of them (`pickup_supported_postal_codes`, `fulfillment_inbound_shipment_status_changes`) is unaffected.
- Identifiers are always double-quoted, so unusual names such as `#FILE_PATH` compare without special handling. Object keys are the stored column names.
- Fewer than one compared column fails `build_compare_columns`.
- Drift fails the `check_schema_drift` task: a non-excluded column on one replica only. The Slack alert repeats every 4h or weekly run until the schemas match or the YAML is updated. The task sits between `build_compare_columns` and `insert_mismatch_data` with `retries=0`, so drift stops that table's row comparison and its Backfila CSVs until the schemas match or the YAML is updated; fix drift by syncing the schemas or excluding the column. The blocking is a deliberate tradeoff: while drift is open the table gets no row-level validation and no drift CSV, in exchange for never asserting on, or repairing from, a schema that hasn't been vetted. An exclude (with its required reason) unblocks the table and records that the drift was acknowledged.

To exclude a column deliberately (a MySQL-only column, a value that differs by design), add it under the table's `exclude_columns` with the reason.

## Default exclusions

`_FIVETRAN_DELETED` and `_FIVETRAN_SYNCED` are excluded for every table via `defaults.exclude_columns` in `tables_config.yaml`. Any other exclusion goes under the table's `exclude_columns`, with a reason.
