---
name: database-migrations
description: Use when creating, editing, or reviewing database schema migrations, adding or modifying DbEntity fields, changing columns, tables, indexes, or choosing SQL column types. Also use when planning schema changes or writing a design doc or plan that adds columns or tables. Covers .sqm migration files, rollout sequencing, column conventions, entity registration, and contentious-table alternatives.
paths:
  - "**/src/main/kotlin/**/Db*.kt"
  - "**/src/*/resources/**/*.sqm"
metadata:
  id: 334e4253-5087-4152-aa72-5a95664833b6
  version: 19
  product_area: DATABASE
file_review_triggers:
  - "**/*.sqm"
  - "**/Db*.kt"
---

# Database Migration Conventions

## Critical Rules (always apply)

- When you add, remove, or modify a column on a DbEntity, you MUST create a `.sqm` migration file
- Run `./scripts/create_migration.py $SERVICE_NAME` to generate the file. Use the service's
  directory name as it appears in the repo root (e.g. `backend` for the monolith, `shipping`
  for shipping, `catalogs` for catalogs). On success the script prints `Created empty file <path>`.
  If it fails, or the service directory is ambiguous, ask the user for the directory name.
  Do not guess the service name.
- **Never rename, re-version, or edit a `.sqm` file after Goose has started or applied it** — including
  after rebasing onto `main`. Flyway runs with `.outOfOrder(true)`, so a migration version does not need
  to be newer than other migrations that landed on `main` in the meantime (only newer than the service's
  `__baseline.sqm`). Renaming an already-applied migration makes Goose fail the old version as removed and
  re-run the new version against a schema where the change already exists; bypassing with
  `break-glass-to-ignore-migration-checks` leaves the new version missing from `schema_version` and breaks
  production startup (`DatabaseMigrator.applyMigrations()` rejects pending migrations). Even before Goose
  starts a migration, do not bump its version on rebase unless it collides with an existing filename or
  predates a new `__baseline.sqm`.
- Each `.sqm` file can only modify ONE table — use separate files for multiple tables
- When creating a new table, you MUST add its DbEntity mapping to the correct entity module in the same change (for example, CRM tables belong in `CrmEntitiesModule`). This prevents missing-entity registration issues at runtime.
- Migration rollout policy: add nullable columns first, backfill separately, and enforce non-null in a later migration.
- MySQL tokens and enums both use `utf8mb4_bin` collation (case-sensitive); only use `utf8mb4_general_ci` if the column requires case-insensitive lookups
- MySQL tokens: `VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin`
- MySQL enums: `VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL` (never use SQL `ENUM(...)` type)
- CockroachDB tokens/enums: `VARCHAR(32) DEFAULT NULL` (no explicit charset/collation)
- CockroachDB case-insensitive values, such as emails. Pick one approach per column, because CockroachDB's `lower()`
  rejects collated strings:
  - Default for new columns: keep the column uncollated, `VARCHAR(255) DEFAULT NULL`, and add an expression index on
    `lower(column)`. Match with the `lower()` helpers in `CockroachDBRestrictions`, or with `addMigratingEqIgnoreCase`
    and `addMigratingInIgnoreCase` (see the `yawn` skill), so the same query code runs on MySQL and CockroachDB.
  - `VARCHAR(255) COLLATE en_US_u_ks_level2 DEFAULT NULL` only for columns that are already collated, or for a
    CockroachDB-only table queried by equality through legacy `TypedCriteria` with `addCaseInsensitiveEq`, which
    collates the parameter. Yawn has no collated-equality helper, so new Yawn queries use the default above.
- Preserve existing table type conventions (for example, `TIMESTAMP(0)`) unless there is an explicit reason to deviate.
- Add new columns immediately after a related column unless it's a large table (see below); consider if an index is needed
- MySQL indexes: use `ADD KEY` in `ALTER TABLE` statements
- CockroachDB indexes: use `CREATE INDEX` syntax
- Do not add foreign key constraints in migration files. We do not use foreign keys on table relationships. Only add a foreign key if the user explicitly asks for it.
- For new columns, default to nullable first; do not inline backfill in the initial schema migration unless explicitly requested.
- **Dual-live MySQL + CRDB tables:** Extracted services opt monolith tables in: look up
  `CRDB_DUAL_MIGRATION_TABLES_OPT_IN_BACKEND_OWNS_MYSQL` on `CrdbDualMigrationSetting` in `appdash/appdash-settings`.
  Services in `CRDB_DUAL_MIGRATION_TABLES_AUTODISCOVERY_SERVICES` (currently `crm`) opt tables out
  instead: every table that exists on both databases is dual-live
  unless listed in `CRDB_DUAL_MIGRATION_TABLES_AUTODISCOVERY_EXCLUSIONS`, so for those treat any table
  with a `db/cockroachdb` `CREATE TABLE` as opted in. If you cannot determine
  `ENABLE_CRDB_DUAL_MIGRATION_260825`, assume it is enabled. Opted-in tables require a
  matching twin for column-affecting or `DROP TABLE` changes on **either** MySQL or CRDB
  (`CREATE TABLE`, index-only, and `source_version`-only ALTERs do not), plus a Goose
  self-serve acknowledgment that any live DMS task replicating the table will be
  restarted after the migration lands (or that none exists). Goose rejects `source_version`
  ALTERs mixed with other schema; put them in their own `.sqm` (a non-unique index may share that file). Edge cases:
  `appdash/.agents/skills/crdb-dual-migration-gate/SKILL.md`. If that file is not readable,
  stop and ask the user to confirm the dual-migration requirements before proceeding.
- **Services that own both MySQL and CRDB (currently `crm`):** MySQL DDL goes in
  `<service>/src/main/resources/db/migration/com/faire/<service>/`, CRDB DDL goes in
  `<service>/src/main/resources/db/cockroachdb/com/faire/<service>/` with the **exact same file name
  and version**. Goose finds the CRDB file by replacing `db/migration/` with `db/cockroachdb/` in the
  path, and silently skips CRDB on any mismatch. That file is the CRDB mirror, and for dual-live
  tables it must also be the CRDB twin. Details: "Mirror vs twin" and "Twin path conventions:
  services owning both schemas" in `appdash/.agents/skills/crdb-dual-migration-gate/SKILL.md`.

## Best Practices

Apply the large-table and contentious-table checks below when you plan the schema, including in design docs.
If you keep a column on such a table, record the new-table option and why you rejected it in the doc's
Alternatives section.

### Large tables

We consider tables with `O(products)` rows or more "large" (e.g. `product_options` and `order_items` are definitely large).

Think carefully if you are considering migrating such tables as they can be slow to migrate and/or backfill (days or weeks). Consider these options in order:

1. Prefer creating a new table for this new feature; you can left join this new table from the large table.
2. Avoid changing an existing column in place. Dropping a column or adding a new column at the end is much faster.
3. When you have to add a new column, think hard about how to make the default value useful so you don't need to run a custom backfill.
4. If a custom backfill is unavoidable, stop and ask the author to read this [doc](https://app.notion.com/p/faire/Why-is-my-backend-backfill-migration-etc-so-slow-4152efb5c25a8007b73ad9409450cca4?source=copy_link).

### Contentious tables (MySQL only)

The list is the `GooseSetting.CONTENTIOUS_MIGRATION_TABLES` value in
`appdash/appdash-settings/src/settingsValues/kotlin/com/faire/appdash/GooseSettingConfigurationModule.kt`, keyed by
service (for example `backend`, `crm`). Check each table you plan to alter and each table that replicates it in another
service. For example, the monolith's `brand_customers` replicates CRM's `brand_customers`.

Before you add a column to a contentious table, stop and propose a new table to the author:

- Prefer a one-to-one side table keyed by the parent row's token, with a unique key in the `CREATE TABLE`. This matters
  most when only some rows will have a value. The `brand-order-sub-tables` feature guide
  (`orders/orders-migrating/orders-migrating-persistence/src/main/kotlin/com/faire/orders/brand_orders/.agents/skills/brand-order-sub-tables/SKILL.md`)
  shows the pattern.
- A replica does not have to copy the source table's schema. Store a new replicated field in a side table on the
  replica, or read it from the owning service.
- Instant DDL does not make this safe. `ADD COLUMN ... ALGORITHM=INSTANT` still needs a metadata lock on the whole table,
  and fails with a 1205 lock-wait timeout while long transactions hold locks on it. The number of rows that use the
  new column does not change this.
- Add the column only if the author still wants it after they see the side-table option. Then warn them that the
  cutover needs a Platform override, an off-peak window, and possibly paused jobs or backfills, and can delay the PR.

## Example .sqm files

### MySQL

Adding a column:

```sql
ALTER TABLE `my_table`
  ADD COLUMN `brand_token` VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin DEFAULT NULL;
```

Adding an index:

```sql
ALTER TABLE `my_table`
  ADD KEY `idx_my_table_brand_token` (`brand_token`);
```

### CockroachDB

Adding an index:

```sql
CREATE INDEX idx_brand_token ON my_table (brand_token);
```

## Full Guidance

Read this file for the complete migration workflow (staging/prod process, dropping columns, Goose):

- `.cursor/rules/generated/standards/migrations.mdc`
- [Database migration workflow](https://www.notion.so/faire/757a06e94b7e4d6096a2a225f2e09fdb)
