---
name: entity-change-log
description: >
  Use Faire's Entity Change Log (ECL) to answer questions about historical database state:
  "when did column X change?", "what was the value before?", "which request changed this?",
  or to reconstruct an entity's timeline. Works with any `@LoggedEntity` across Faire services.
user-invocable: true
metadata:
  product_area: DATABASE
  id: 2890a1f8-fa93-4bc6-8180-a38fc9c66856
  version: 2
---

# Entity Change Log (ECL)

The Entity Change Log is Faire's column-level audit trail of every change to a change-logged
database row. It answers questions a current-state snapshot cannot:

- **What was the value before it changed?**
- **When exactly did column X change, and what did it change from/to?**
- **Which request / operation / user made the change?** (for correlation with Datadog logs)
- **Reconstruct an entity's full timeline.**

Use this whenever an investigation needs _historical_ state, not just the current row.

## How it works (so you know what to trust)

A DB entity that is annotated `@LoggedEntity` (`com.faire.persistence.LoggedEntity`, defined at
`core/core-persistence/core-persistence-api/src/main/kotlin/com/faire/persistence/LoggedEntity.kt`)
has its field changes captured by
`core/core-ecl/src/main/kotlin/com/faire/ecl/EntityChangeLogListener.kt`,
a Hibernate `PostInsert` / `PostUpdate` listener. On commit it emits one row **per changed field**
to the service's Kinesis change-log stream, which is replicated to Snowflake.

Implications you must internalize:

- **Only `@LoggedEntity` entities are logged.** Before relying on the ECL for a table, confirm the
  backing Kotlin entity is annotated `@LoggedEntity` (grep the `Db*` class). If it isn't, there is
  no history.
- **One row per _changed_ field.** A field is logged only when `old_value.toString() !=
new_value.toString()`. No row = no observed change (or the change was filtered, see below).
- **Soft deletes show up as a normal field change** (e.g. `deleted` flips `false`→`true`). A
  _hard_ `DELETE` is **not** captured at column level — there is no post-delete event listener.
- `OPERATION` keys off the **prior value**, not insert-vs-update: it is `ADD` whenever the old value
  was null (on insert, **and** on the first update that populates a previously-null field) and
  `REPLACE` when an existing non-null value changes. So `ADD` does **not** mean "insert" — a field's
  first real value can arrive as `ADD` long after the row was created. Order by `CHANGED_AT` to read a
  field's timeline rather than inferring it from `OPERATION`.

### What is NOT logged

- Fields annotated `@LoggedEntity.Skip`.
- Globally skipped field names (the `skip-field-names` Guice set).
- `SecretString` columns and other restricted types (access tokens, secrets) — never logged.
- Values whose type isn't a supported scalar/enum/`DbEntity`/`@SerializeAsJson` field. Complex
  objects are dropped unless the field is `@SerializeAsJson` (then logged as JSON, truncated at
  1000 chars).

> **Inherited-field caveat:** `@LoggedEntity.Skip` and `@SerializeAsJson` are only honored on fields
> **declared directly on the entity class**. The listener resolves these annotations via
> `declaredFields`, so on a field inherited from a **superclass**, `@LoggedEntity.Skip` is ignored
> (the field is still logged) and `@SerializeAsJson` falls back to `toString()` instead of JSON.
> Don't assume a base-class field is absent from the ECL or JSON-formatted — verify against the data.

## Where the data lives

The main ECL covers the backend monolith. Services have their own ECL tables.
Choose based on the service that owns the entity:

| ECL table                              | Service / scope                               | Example tables tracked                                                    |
| -------------------------------------- | --------------------------------------------- | ------------------------------------------------------------------------- |
| `KINESIS.ENTITY_CHANGE_LOG`            | **Backend monolith** (most tables)            | `brands`, `users`, `brand_orders`, `brand_leads`, `products`, `retailers` |
| `KINESIS.PAYMENTS_ENTITY_CHANGE_LOG`   | Payments service                              | `payments`, `faire_pays`, `refunds`, `financial_invoices`                 |
| `KINESIS.CATALOGS_ENTITY_CHANGE_LOG`   | Catalogs service                              | `products`, `product_options`, `product_option_prices`                    |
| `KINESIS.CARTS_ENTITY_CHANGE_LOG`      | Carts service                                 | Cart-related entities                                                     |
| `KINESIS.CRM_ENTITY_CHANGE_LOG`        | CRM service                                   | CRM-related entities                                                      |
| `KINESIS.ADS_SERVER_ENTITY_CHANGE_LOG` | Ads server                                    | Ads-related entities                                                      |
| `KINESIS.TRANSLATOR_ENTITY_CHANGE_LOG` | Translator service                            | Translation entities                                                      |
| `KINESIS.FAIRESYNC_ENTITY_CHANGE_LOG`  | **Shop Integration** (POS/Shopify/Lightspeed) | `pos_orders`, `pos_products`, `brand_links`, `product_option_matches`     |
| `RETAILERS_POS.ENTITY_CHANGE_LOG`      | Retailers POS (separate schema)               | POS-specific entities                                                     |

If unsure which ECL table holds your entity, check the main monolith ECL first, then
try the service-specific one matching the domain.

## Schema (columns) and their meaning

All `*_ENTITY_CHANGE_LOG` tables share this schema:

| Column                              | Meaning                                                                                                                              |
| ----------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------ |
| `ENTITY_ID`                         | **The numeric primary key (`id`) of the changed row.** This is your main filter. Not the string token.                               |
| `TABLE_NAME`                        | The SQL table name (the entity's `@Table(name = ...)`), e.g. `brand_links`, `pos_product_options`.                                   |
| `COLUMN_NAME`                       | **The Hibernate property name = the Kotlin field name** — see the gotcha below. e.g. `pushUpc`, `upc`.                               |
| `OLD_VALUE`                         | Prior value as a string (`null` on insert / first set).                                                                              |
| `NEW_VALUE`                         | New value as a string.                                                                                                               |
| `OPERATION`                         | `ADD` (prior value null — insert or first populate) or `REPLACE` (changing a non-null value).                                        |
| `CHANGED_AT`                        | When the change committed (use this for ordering / "as of" queries). **Always filter on a bounded `CHANGED_AT` range** — see Step 2. |
| `ENTITY_VERSION`                    | The entity `@Version` at the time — tiebreaker for ordering near-simultaneous changes.                                               |
| `MDC_OP`                            | **The logging operation id of the request that made the change** — join key to Datadog logs.                                         |
| `USER_ID`                           | Acting user id, when the change happened in a user-context request (often null for jobs).                                            |
| `API_PARTNER_ID`                    | Acting API partner, when applicable.                                                                                                 |
| `VISIT_ID` / `USER_SESSION_ID`      | Session/visit context, when available.                                                                                               |
| `ID`                                | Unique id of the change-log row itself.                                                                                              |
| `BACKFILLED_AT` / `BACKFILL_SOURCE` | Set when the row was backfilled rather than emitted live — treat backfilled values with caution.                                     |
| `LOADED_AT`                         | When Snowflake ingested the row (replication time, ≥ `CHANGED_AT`).                                                                  |

### ⚠️ Gotcha: `COLUMN_NAME` is the _field_ name, not always the SQL column

`COLUMN_NAME` is Hibernate's property name (the Kotlin field name). Whenever the SQL column differs
from the field name — via an explicit `@Column(name = "...")` **or** Faire's snake_case physical
naming strategy (a camelCase field maps to a snake_case column) — the ECL records the **field name**
while the current-state replicated table uses the **SQL column name**. They diverge:

| Entity / field (Kotlin)                | ECL `COLUMN_NAME`          | SQL column / current-state table column |
| -------------------------------------- | -------------------------- | --------------------------------------- |
| `DbBrandLink.automaticProductMatching` | `automaticProductMatching` | `automatic_sku_matching`                |
| `DbPosProductOption.upc`               | `upc`                      | `upc`                                   |
| `DbBrandLink.pushUpc`                  | `pushUpc`                  | `push_upc`                              |

Most fields match. When a timeline query returns nothing for a column you expected, check the
entity source: the ECL `COLUMN_NAME` you should filter on is the **Kotlin field name**.

### Value formatting

- Enums are logged by `name` (e.g. `MATCHED`).
- `DbEntity` references are logged as the referenced entity's `id` (a number), not a token.
- `@SerializeAsJson` fields are logged as JSON (truncated at 1000 chars).
- Everything else is `value.toString()` — `OLD_VALUE`/`NEW_VALUE` are always text; cast in SQL when
  you need numeric comparison.

## Step 1 — find the `ENTITY_ID`

The ECL is keyed by the numeric `id`, but tickets give you string tokens (`b_…`, `po_…`, a SKU,
etc.). Resolve the id from the current-state replicated table first. Example (shop-integration):

```sql
-- numeric id of a brand_links row from its brand link token
SELECT ID, TOKEN FROM ANALYTICS.RETAILERS_POS.BRAND_LINKS WHERE TOKEN = 'rpbl_...';

-- numeric id of a pos_product_options row from its SKU within a pos_link
SELECT ID, SKU, UPC FROM ANALYTICS.RETAILERS_POS.POS_PRODUCT_OPTIONS
WHERE SKU = 'RINGF-6' AND POS_LINK_ID = <pos_link_id>;
```

## Step 2 — query the change log

Filter by `ENTITY_ID` + `TABLE_NAME` (+ `COLUMN_NAME`). Always include `TABLE_NAME` because numeric
ids are only unique within a table.

### Bound event time and ingestion time separately

These tables hold the **full column-level audit history of the entire service**, going back years.
`ENTITY_ID`, `TABLE_NAME`, and even a narrow `CHANGED_AT` range can still leave an expensive scan.
Use `CHANGED_AT` for the event-time question and a bounded `LOADED_AT` range to limit the ingestion scan.
`LIMIT` alone does not bound the scan.

- If the ticket/investigation gives you a rough timeframe, use that (with some padding, e.g. ± a few
  days).
- If you don't know the timeframe, start narrow (e.g. the last 7–30 days) and widen only if the query
  comes back empty — don't start with an unbounded or multi-year scan "just to be safe."
- Keep both `CHANGED_AT` bounds for a timeline. For an "as of T" lookup, keep the upper bound at `T`.
- Choose a wider `LOADED_AT` window to allow for replication delay and backfills; record both windows.
  The examples below use two extra days, not a guaranteed ingestion-delay limit.
- An empty ingestion window does not prove that no matching event exists. Search later ingestion windows for delayed rows.
  For older history or latest-row lookups, extend coverage in bounded intervals and compare results by `CHANGED_AT`, not `LOADED_AT`.
  If ingestion coverage remains incomplete, report the historical value as unestablished.

**Timeline of one field:**

```sql
SELECT CHANGED_AT, OLD_VALUE, NEW_VALUE, OPERATION, MDC_OP, USER_ID, ENTITY_VERSION
FROM ANALYTICS.KINESIS.FAIRESYNC_ENTITY_CHANGE_LOG
WHERE ENTITY_ID = 4064
  AND TABLE_NAME = 'brand_links'
  AND COLUMN_NAME = 'pushUpc'
  AND CHANGED_AT BETWEEN '2026-04-01' AND '2026-05-01'
  AND LOADED_AT >= '2026-04-01' AND LOADED_AT < '2026-05-03'
ORDER BY CHANGED_AT DESC
LIMIT 20;
```

**All changes to a row (full audit):**

```sql
SELECT CHANGED_AT, COLUMN_NAME, OLD_VALUE, NEW_VALUE, OPERATION, MDC_OP
FROM ANALYTICS.KINESIS.FAIRESYNC_ENTITY_CHANGE_LOG
WHERE ENTITY_ID = 317960575
  AND TABLE_NAME = 'pos_product_options'
  AND CHANGED_AT BETWEEN '2026-04-01' AND '2026-05-01'
  AND LOADED_AT >= '2026-04-01' AND LOADED_AT < '2026-05-03'
ORDER BY CHANGED_AT DESC
LIMIT 200;
```

**"What was the value as of timestamp T?"** — the last `NEW_VALUE` at or before T.
This query covers one ingestion interval; extend coverage as described above before treating it as the full history:

```sql
SELECT NEW_VALUE
FROM ANALYTICS.KINESIS.FAIRESYNC_ENTITY_CHANGE_LOG
WHERE ENTITY_ID = 317960575
  AND TABLE_NAME = 'pos_product_options'
  AND COLUMN_NAME = 'upc'
  AND CHANGED_AT <= '2026-05-01T00:00:00'
  AND LOADED_AT >= '2026-04-01' AND LOADED_AT < '2026-05-03'
ORDER BY CHANGED_AT DESC, ENTITY_VERSION DESC
LIMIT 1;
```

`ENTITY_VERSION DESC` is the tiebreaker: two writes can share the same `CHANGED_AT` millisecond, so
ordering by `CHANGED_AT` alone can return the wrong "as of" value.

If **no row** is returned, do **not** fall back to the current-state table — it holds _today's_ value,
and copying that back to `T` invents a false timeline. The value at `T` is the field's `ADD` (initial)
value **only if that `ADD`'s `CHANGED_AT` is also `<= T`** (the row existed and the field was first set
at/before `T`). If the earliest `ADD` is **after** `T`, the row didn't exist yet at `T`; if there's no
`ADD`/initial record for the field at all, treat the value as **unknown** as of `T` rather than
assuming the current value.

**When did a field most recently change to a value?** Use the **latest** matching transition, not
`MIN` — a toggle can be enabled, disabled, then re-enabled, so the _first_ time it became `true` is
usually the wrong reference point. As above, extend ingestion coverage before treating this interval's result as the latest transition:

```sql
SELECT CHANGED_AT AS most_recent_enable
FROM ANALYTICS.KINESIS.FAIRESYNC_ENTITY_CHANGE_LOG
WHERE ENTITY_ID = 4064 AND TABLE_NAME = 'brand_links'
  AND COLUMN_NAME = 'pushUpc' AND NEW_VALUE = 'true'
  AND LOADED_AT >= '2026-04-01' AND LOADED_AT < '2026-05-03'
ORDER BY CHANGED_AT DESC, ENTITY_VERSION DESC
LIMIT 1;
```

For "is it on now, and since when", the current-state `*_enabled_at` column (e.g.
`brand_links.push_upc_enabled_at`, cleared on disable) is authoritative — `MIN(CHANGED_AT)` returns an
obsolete enable time after a disable/re-enable cycle.

## Step 3 — correlate a change to its cause (Datadog)

`MDC_OP` is the operation id of the request/job that performed the write. Take an interesting
change's `MDC_OP` and search Datadog for that operation id to find the code path, the job name, and
any errors around the same moment. This turns "the value changed at 14:02:11" into "the
`FaireBrandInventoryPusherJob` run at 14:02:11 did it." `CHANGED_AT` + the entity tokens are also
good Datadog correlation anchors when `MDC_OP` is missing.

## Caveats

- **Bound the scan with `LOADED_AT`.** Keep `CHANGED_AT` for event-time semantics.
  Latest-row lookups also need bounded ingestion intervals; see Step 2 for coverage and delayed-row limits.
- **Replication lag:** `LOADED_AT` ≥ `CHANGED_AT`. Very recent changes may not be in Snowflake yet.
- **Backfilled rows:** if `BACKFILL_SOURCE` is set, the value was reconstructed, not observed — note
  it and lower confidence.
- **Ordering:** prefer `CHANGED_AT`; use `ENTITY_VERSION` as a tiebreaker for writes in the same
  millisecond.
- **No row ≠ no change** if the field is `@LoggedEntity.Skip`, a secret, or an unsupported type.
  Confirm the field is actually logged before concluding "it never changed."

## Using this skill as a review lens

When a code reviewer (e.g. Faire Review) loads this skill for a PR, its scope is **ECL usage
only**: code, SQL, or agent/skill instructions that query an `*_ENTITY_CHANGE_LOG` table or draw
conclusions from `@LoggedEntity` history. A review finding from this skill must be one of the
mistakes this document warns about, each of which yields a wrong answer or a runaway query:

- An ECL query with no `CHANGED_AT` lower and upper bound, other than a `LIMIT 1` latest-row
  lookup.
- An ECL query without bounded `LOADED_AT` intervals, or a historical conclusion that ignores incomplete ingestion coverage.
- Filtering `COLUMN_NAME` on the SQL column name where it differs from the Kotlin field name.
- Filtering `ENTITY_ID` by a string token, or omitting `TABLE_NAME`.
- Reading `OPERATION = ADD` as "the row was inserted".
- Using `MIN(CHANGED_AT)` for a most-recent transition, or an "as of T" lookup without the
  `ENTITY_VERSION` tiebreaker.
- Filling a missing "as of T" value from the current-state table.
- Concluding "never changed" for an entity that is not `@LoggedEntity`, or for a field that is not
  logged (`@LoggedEntity.Skip`, secrets, unsupported types, the inherited-field caveat, hard
  deletes).
- Querying a different service's ECL table than the one that owns the entity.

Everything else is out of scope for this skill, even when it appears in the same file as an ECL
query: tool or MCP configuration, which integrations an agent can reach, other data sources,
workflow structure, and prose quality. Emit zero findings for those and leave them to other
reviewers. If the change does not use the ECL, this skill has nothing to review.
