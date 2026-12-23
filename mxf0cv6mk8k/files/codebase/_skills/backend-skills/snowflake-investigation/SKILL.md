---
name: snowflake-investigation
user-invocable: false
description: "Use when investigating a production issue in Snowflake: entity state, column change history from the Entity Change Log, impact counts or experiment bucketing. Finds the right ANALYTICS schema first."
metadata:
  id: 612a25b1-1b72-45be-a723-4266548a3377
  version: 5
  product_area: AI_TOOLS
---

# Snowflake Investigation

Utility skill for querying Snowflake during RCA investigations. Use this when you need
source-of-truth entity data, change history, or precise impact counts that Datadog log
analysis cannot provide.

## When to Use

Invoke this skill when you need to:

- **Quantify impact** — exact counts of affected entities (retailers, brands, orders)
- **Reconstruct entity history** — who changed what field, when, via Entity Change Log
- **Confirm current state** — look up an entity by token or ID in production mirror
- **Verify experiment bucketing** — check setting assignments for a retailer/brand
- **Prove a hypothesis with data** — when logs suggest a pattern but you need confirmation

Do NOT use Snowflake for:

- Real-time error investigation (use Datadog)
- Deployment correlation (use Slack / GitHub)
- Data from the last few minutes (replication lag varies, typically 15 min to 1 hour)

## MCP Tools

- `snowflake:snowflake_query` — execute a Snowflake SQL statement and return results

## Schema Discovery

Always start in the repo, not Snowflake. Searching Snowflake first is slow and often
lands on the wrong schema.

### 1. Find the DbEntity

```bash
# By entity name
rg "class DbProductOptionMatch" --glob "*.kt"

# By table name
rg '@Table\(name = "product_option_matches"\)' --glob "*.kt"
```

Read the entity file for:

- `@Table(name = "...")` → MySQL table name (usually snake_case plural)
- `@Column` / `@Column(name = "...")` → column name when the Kotlin field differs
- `@JoinColumn` on `@ManyToOne` → FK column (default `{field}_id`, e.g. `retailer_link_id`)
- `@ManyToOne` / `@OneToOne` → join targets for related tables

The owning module of that file tells you which Snowflake schema to use (step 4).

### 2. Confirm columns in `.sqm` migrations

Migrations live under `{module}/src/main/resources/db/migration/com/faire/{service}/`.

```bash
rg "CREATE TABLE \`product_option_matches\`" --glob "*.sqm"
```

Use the baseline `*__baseline.sqm` for full `CREATE TABLE` definitions; later `.sqm`
files for added or altered columns.

### 3. Map Kotlin fields → SQL columns

| Kotlin pattern                                       | Snowflake column            | Notes                          |
| ---------------------------------------------------- | --------------------------- | ------------------------------ |
| camelCase pro perty                                  | snake_case                  | Default Hibernate naming       |
| `@Column(name = "product_option_token")`             | `product_option_token`      | Explicit name wins             |
| `Token<PRODUCT_OPTION>` field `product_option_token` | `product_option_token`      | varchar, values like `po_…`    |
| `Id<DbEntity>` / `lateinit var id`                   | `id`                        | Numeric PK                     |
| `@JoinColumn` on `retailer_link`                     | `retailer_link_id`          | FK to the joined table's `id`  |
| `createdAt` / `updatedAt` (`DbTimestampedEntity`)    | `created_at` / `updated_at` | Timestamps                     |
| Enum `@Enumerated(STRING)`                           | varchar                     | Stored as the enum name string |

ECL exception: `ANALYTICS.KINESIS.*_ENTITY_CHANGE_LOG` records the entity's literal
Hibernate/Kotlin property name as `column_name`, not the SQL column name — look it up
on the `Db*` class itself rather than assuming camelCase. Most monolith entities use
camelCase fields (`emailAddress`), but some entities declare snake_case Kotlin
properties to mirror legacy columns (e.g. shop-integration's `DbProductOptionMatch`
has `pos_product_option_external_id`, `link_status`, `retailer_link`), and ECL
records those names verbatim. Always bound ECL queries on `table_name` + `entity_id`

- a `changed_at` window; omitting any of the three scans the full stream and times
  out. See Entity Change Log below.

### 4. DbEntity → Snowflake table

| DbEntity               | `@Table`                 | Owning service   | Snowflake current-state schema                   |
| ---------------------- | ------------------------ | ---------------- | ------------------------------------------------ |
| `DbUser`               | `users`                  | Monolith         | `ANALYTICS.PRODUCTION.USERS`                     |
| `DbBrand`              | `brands`                 | Monolith         | `ANALYTICS.PRODUCTION.BRANDS`                    |
| `DbProductOptionMatch` | `product_option_matches` | shop-integration | `ANALYTICS.RETAILERS_POS.PRODUCT_OPTION_MATCHES` |
| `DbRetailerLink`       | `retailer_links`         | shop-integration | `ANALYTICS.RETAILERS_POS.RETAILER_LINKS`         |

Snowflake identifiers are case-insensitive; `ANALYTICS.PRODUCTION.users` and `USERS`
both work.

A recently created backend table may have no Snowflake replica yet. After mapping
from the entity, confirm the table exists before writing a query against it:

```sql
DESCRIBE TABLE ANALYTICS.<SCHEMA>.<TABLE_NAME>;
```

Use the fully qualified table name from the repo mapping. `DESCRIBE TABLE` returns
the columns and types directly. Even schema- and table-filtered
`INFORMATION_SCHEMA.COLUMNS` queries can reach the warehouse timeout.

If `DESCRIBE TABLE` is unavailable, use this scoped fallback:

```sql
SELECT column_name, data_type
FROM ANALYTICS.INFORMATION_SCHEMA.COLUMNS
WHERE table_schema = '<SCHEMA>' AND table_name = '<TABLE_NAME>'
ORDER BY ordinal_position;
```

If the table is not found, search (this is a fallback, not the first step):

```sql
SELECT table_schema, table_name
FROM ANALYTICS.INFORMATION_SCHEMA.TABLES
WHERE table_name ILIKE '%<keyword>%'
ORDER BY table_schema, table_name;
```

To confirm a table syncs to Snowflake, check Fivetran table lists under
`platform-configs/infra/terraform/data_engineering/datalake-fivetran/files/tables/mysql/`
(monolith: `indigofair.yaml`).

## Schema Routing

| Schema                            | Database source                       | Use for                                                       |
| --------------------------------- | ------------------------------------- | ------------------------------------------------------------- |
| `ANALYTICS.PRODUCTION.*`          | Monolith MySQL (indigofair)           | Default for backend-persistence entities                      |
| `ANALYTICS.RETAILERS_POS.*`       | shop-integration DB                   | POS links, retailer links, product option matches             |
| `ANALYTICS.CATALOGS.*`            | catalogs service                      | Faire catalog products/options                                |
| `ANALYTICS.<SERVICE>.*`           | Other microservices                   | e.g. `MESSENGER`, `CRM`, `PAYMENTS`                           |
| `ANALYTICS.KINESIS.*`             | Change streams                        | ECL, setting assignments (not current state)                  |
| `ANALYTICS.CANONICAL.*`           | Stable analytics layer                | Aggregated metrics, spine joins (`retailers`, `brand_orders`) |
| `ANALYTICS.ETL_*`                 | Derived DAG tables                    | Risk scores, model outputs                                    |
| `ANALYTICS.CANONICAL_SNAPSHOTS.*` | Point-in-time snapshots keyed by `ds` | Historical state on a specific date                           |

## Entity Change Log (ECL)

For full ECL documentation (mechanism, schema, caveats, query patterns), read the
**`entity-change-log`** skill from shared-eng (`../shared-eng/skills/entity-change-log/SKILL.md`).
Below is a quick-reference for RCA investigations.

### Which ECL table to use

| ECL table                              | Service / scope                               | Example tables tracked                                                    |
| -------------------------------------- | --------------------------------------------- | ------------------------------------------------------------------------- |
| `KINESIS.ENTITY_CHANGE_LOG`            | **Backend monolith** (most tables)            | `brands`, `users`, `brand_orders`, `brand_leads`, `products`, `retailers` |
| `KINESIS.PAYMENTS_ENTITY_CHANGE_LOG`   | Payments microservice                         | `payments`, `faire_pays`, `refunds`, `financial_invoices`                 |
| `KINESIS.CATALOGS_ENTITY_CHANGE_LOG`   | Catalogs microservice                         | `products`, `product_options`, `product_option_prices`                    |
| `KINESIS.CARTS_ENTITY_CHANGE_LOG`      | Carts microservice                            | Cart-related entities                                                     |
| `KINESIS.CRM_ENTITY_CHANGE_LOG`        | CRM microservice                              | CRM-related entities                                                      |
| `KINESIS.ADS_SERVER_ENTITY_CHANGE_LOG` | Ads server                                    | Ads-related entities                                                      |
| `KINESIS.TRANSLATOR_ENTITY_CHANGE_LOG` | Translator microservice                       | Translation entities                                                      |
| `KINESIS.FAIRESYNC_ENTITY_CHANGE_LOG`  | **Shop Integration** (POS/Shopify/Lightspeed) | `pos_orders`, `pos_products`, `brand_links`, `product_option_matches`     |
| `RETAILERS_POS.ENTITY_CHANGE_LOG`      | Retailers POS (separate schema)               | POS-specific entities                                                     |

### Essential ECL rules

1. **Always filter** `table_name` + `entity_id` + `changed_at` time window (omitting any causes timeouts)
1. **`entity_id`** is the numeric MySQL PK (`NUMBER` type), not the string token
1. **`column_name`** is the entity's literal Hibernate/Kotlin property name, not the SQL column name — check the `Db*` class rather than assuming camelCase; most fields are camelCase (`emailAddress`), but some entities declare snake_case properties (e.g. shop-integration's `pos_product_option_external_id`, `link_status`)
1. **`MDC_OP`** correlates the change to a Datadog request — use it to find what code path made the change

## RCA Query Templates

### Entity state lookup

```sql
-- By token
SELECT id, token, email_address, state, active, created_at, updated_at
FROM ANALYTICS.PRODUCTION.USERS
WHERE token = '<user_token>';

-- By ID
SELECT id, token, state, first_active_at, created_at
FROM ANALYTICS.PRODUCTION.BRANDS
WHERE id = <brand_id>;
```

### Impact quantification

```sql
-- Count affected entities with conditions
SELECT
  COUNT(*) AS total_affected,
  COUNT(CASE WHEN <condition> THEN 1 END) AS subset_count
FROM ANALYTICS.PRODUCTION.<TABLE>
WHERE <incident_filter>
  AND created_at >= '<incident_start>';
```

### Experiment bucket verification

```sql
SELECT bucket_name, COUNT(*) AS assignments, COUNT(DISTINCT identifier) AS unique_entities
FROM ANALYTICS.KINESIS.SETTING_ASSIGNMENTS
WHERE setting_name = '<EXPERIMENT_SETTING_NAME>'
  AND is_pretest = false
  AND created_at >= '<experiment_start>'
GROUP BY 1;
```

Always filter `is_pretest = false` for real assignments.

## Pitfalls

| Pitfall                                                            | Correction                                                                                                                                                                                                                                                     |
| ------------------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Searching Snowflake tables blindly                                 | Start with the DbEntity and `.sqm` migrations; Snowflake `INFORMATION_SCHEMA` is a fallback after the repo mapping                                                                                                                                             |
| Assuming every table is `ANALYTICS.PRODUCTION.*`                   | Route by owning service: shop-integration → `RETAILERS_POS`, catalogs → `CATALOGS`, other microservices → `ANALYTICS.<SERVICE>`                                                                                                                                |
| Assuming ECL `column_name` is always camelCase                     | It's the literal Kotlin property name on the `Db*` class, not the SQL column name — check the entity; some entities (e.g. shop-integration's `DbProductOptionMatch`) declare snake_case properties. See shared-eng `entity-change-log` skill for full details. |
| Using token as `entity_id` in ECL                                  | `entity_id` is the numeric MySQL primary key (`NUMBER` type)                                                                                                                                                                                                   |
| Unscoped ECL query                                                 | Always filter `table_name` + `entity_id` + time window; applies to all ECL tables                                                                                                                                                                              |
| Assuming real-time data                                            | Snowflake mirrors have replication lag (typically 15 min to 1 hour); for very recent changes, note the lag in findings rather than treating absence as evidence                                                                                                |
| Column names from Jira not matching Snowflake                      | Prefer the entity/`@Column` mapping; validate with `DESCRIBE TABLE` if still unsure                                                                                                                                                                            |
| Confusing POS "ECL" (External Catalog Link) with Entity Change Log | Different acronym in retailer-POS domain                                                                                                                                                                                                                       |
| Assuming FAIRESYNC_ENTITY_CHANGE_LOG is Salesforce                 | It is Shop Integration (POS/Shopify/Lightspeed), not Salesforce                                                                                                                                                                                                |
| Querying wrong ECL table for a microservice entity                 | Check the ECL routing table above; e.g., payment entities are in `PAYMENTS_ENTITY_CHANGE_LOG`, not the main ECL                                                                                                                                                |

## Domain-Specific Routing

For deeper domain knowledge (per-domain tables, joins, enums, common recipes), reference:
`datascience/.agents/personal/andrew_kephart/knowledge/snowflake_router.md`

Key domain files from that router:

| Domain            | File                        | Covers                                                                  |
| ----------------- | --------------------------- | ----------------------------------------------------------------------- |
| Core foundations  | `snowflake/foundations.md`  | `canonical.retailers`, `canonical.brand_orders`, `brand_order_payments` |
| Payments          | `snowflake/payments.md`     | Charge attempts, processor detail, decline codes                        |
| Risk/underwriting | `snowflake/underwriting.md` | Credit risk, PLI, terms limits                                          |
| IDV/onboarding    | `snowflake/idv.md`          | Identity verification, RVLS, confirmation funnel                        |
| Recovery          | `snowflake/recovery.md`     | Collections, payment plans, retrial                                     |
| Experiments       | `snowflake/experiments.md`  | `setting_assignments`, `entity_change_log`, XP archive                  |
