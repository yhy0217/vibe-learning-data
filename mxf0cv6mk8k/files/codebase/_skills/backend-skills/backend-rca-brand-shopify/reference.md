# Brand Shopify RCA — reference (tables, columns, ECL, Shopify API, query cookbook)

Companion to [SKILL.md](SKILL.md). All paths are relative to repo root. Snowflake names use the
SQL/`@Table` name; the read role used by `snowflake_query` is **not authorized** on
`ANALYTICS.RETAILERS_POS`, so you (with broader access) run those current-state queries — if a table
name errors, the canonical `@Table` name is given here.

## Entity ↔ table ↔ file ↔ change-logged

### shop-integration (current state: `ANALYTICS.RETAILERS_POS.*`; history: `ANALYTICS.KINESIS.FAIRESYNC_ENTITY_CHANGE_LOG`)

| Concept                       | SQL table / ECL `TABLE_NAME`   | Kotlin entity (file)                                                                                                                                 | ECL-logged |
| ----------------------------- | ------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------- | ---------- |
| Shopify store app install     | `pos_links`                    | `shop-integration/shop-integration-common/src/main/kotlin/com/faire/shop_integration/syncpos/common/persistence/DbPosLink.kt`                        | ✅         |
| Per-brand integration prefs   | `brand_links`                  | `shop-integration/shop-integration-brands-shopify/src/main/kotlin/com/faire/shop_integration/link/brand/DbBrandLink.kt`                              | ✅         |
| Shopify product (mirror)      | `pos_products`                 | `shop-integration/shop-integration-common/src/main/kotlin/com/faire/shop_integration/syncpos/common/persistence/DbPosProduct.kt`                     | ✅         |
| Shopify variant (mirror)      | `pos_product_options`          | `shop-integration/shop-integration-common/src/main/kotlin/com/faire/shop_integration/syncpos/common/persistence/DbPosProductOption.kt`               | ✅         |
| Shopify variant prices        | `pos_product_option_prices`    | `shop-integration/shop-integration-common/src/main/kotlin/com/faire/shop_integration/syncpos/common/persistence/DbPosProductOptionPrice.kt`          | ✅         |
| Inventory per location        | `inventory_counts`             | `shop-integration/shop-integration-common/src/main/kotlin/com/faire/shop_integration/syncpos/common/persistence/DbInventoryCount.kt`                 | ✅         |
| Variant ↔ Faire option match | `brand_product_option_matches` | `shop-integration/shop-integration-brands-shopify/src/main/kotlin/com/faire/shop_integration/faire/brand/product_match/DbBrandProductOptionMatch.kt` | ✅         |
| Catalog import run            | `brand_catalog_imports`        | `shop-integration/shop-integration-brands-shopify/src/main/kotlin/com/faire/shop_integration/faire/brand/catalog/DbBrandCatalogImport.kt`            | ✅         |
| Faire brand (replicated)      | `faire_brands`                 | `shop-integration/shop-integration-common/src/main/kotlin/com/faire/shop_integration/faire/brand/DbFaireBrand.kt`                                    | ❌         |
| Faire product (replicated)    | `faire_brand_products`         | `shop-integration/shop-integration-brands-shopify/src/main/kotlin/com/faire/shop_integration/faire/brand/DbFaireBrandProduct.kt`                     | ❌         |
| Faire option (replicated)     | `faire_brand_product_options`  | `shop-integration/shop-integration-brands-shopify/src/main/kotlin/com/faire/shop_integration/faire/brand/DbFaireBrandProductOption.kt`               | ❌         |

> The `faire_brand_*` tables are **read replicas** of the Faire catalog inside shop-integration.
> They are **not** change-logged here — for their history use the **catalogs** ECL (below). Note:
> the user's shorthand "POS_LINK" = the `pos_links` table.

### catalogs (source of truth for Faire products; current state: `ANALYTICS.CATALOGS.*`; history: `ANALYTICS.KINESIS.CATALOGS_ENTITY_CHANGE_LOG`)

| Concept              | SQL table / ECL `TABLE_NAME` | Kotlin entity (file)                                                                                                                |
| -------------------- | ---------------------------- | ----------------------------------------------------------------------------------------------------------------------------------- |
| Faire product        | `products`                   | catalogs `DbCatalogProduct`                                                                                                         |
| Faire product option | `product_options`            | `catalogs/catalogs-products/catalogs-products-persistence/src/main/kotlin/com/faire/catalogs/persistence/DbCatalogProductOption.kt` |
| Faire option prices  | `product_option_prices`      | catalogs price entity                                                                                                               |

## Key columns by table

**`brand_links`** (sync preferences — start here for "X not syncing"). Sync toggles (each content
toggle has a `*EnabledAt` sibling timestamp): `pushUpc`, `pushNames`, `pushDescriptions`,
`pushImages`, `pushSku`, `pushWeight`, `pushHarmonizedSystemCode`, `pushCountryOfOrigin`,
`pushPrices`, `push_orders`, `inventory_sync_enabled`, `automaticProductMatching`
(SQL column `automatic_sku_matching`). Other: `linkState` (UNLINKED/LINKING/LINKED), `setupStage`,
`integrationOnboardingStage`, `inventorySyncMode` (ALL/ACTIVE/SELECTED_LOCATIONS),
`shopifySellingMethod` (UNIT/CASE/MIXED), `defaultCaseSize`, `ongoingPriceSyncBehavior`,
`fulfillmentSyncPreference`, `importProductsToFaireAs`, `deduct_tester_inventory`. Derived helper
(**any-enabled**): `contentSyncEnabled` is true iff **≥1** of the 8 content toggles is on —
`pushNames || pushDescriptions || pushImages || pushSku || pushUpc || pushHarmonizedSystemCode ||
pushWeight || pushCountryOfOrigin` — **not** the legacy all-or-nothing
`pushNames && pushDescriptions && pushImages`. The separate `fullContentSyncEnabled` getter requires
**all 8** on. Each toggle has a sibling `*EnabledAt` timestamp (`pushNamesEnabledAt`,
`pushDescriptionsEnabledAt`, `pushImagesEnabledAt`, `pushSkuEnabledAt`, `pushUpcEnabledAt`,
`pushHarmonizedSystemCodeEnabledAt`, `pushWeightEnabledAt`, `pushCountryOfOriginEnabledAt`) — set on
enable, cleared (null) on disable — so triage every content question at the **per-field** level. See
[areas/content-sync.md](areas/content-sync.md) for the 8-field → Faire attribute table. Joins to
`pos_links` and `faire_brand`.

**Extra content-sync gate (beyond the toggle):** `pushCountryOfOrigin` is necessary but **not
sufficient** — country-of-origin sync also requires the per-brand feature toggle
`ENABLE_SHOPIFY_COUNTRY_OF_ORIGIN_CONTENT_UPDATE_SYNC_251127`, enforced by `NonImageContentSyncValidator`
(in `faire/brand/sync/content_sync/`). If country of origin is "on but not syncing", check that
setting before assuming a stale-toggle timing issue. The other content toggles (`pushNames`,
`pushDescriptions`, `pushSku`, `pushUpc`, `pushHarmonizedSystemCode`, `pushWeight`) gate their fields
on their own.

**`pos_links`**: `token` (`rpos_…`), `merchantId` (Shopify shop id), `linkState`
(BLANK/LINKING/LINKED/UNLINKED), `posType` (SHOPIFY/…), `linkedAt`, `unlinkReason`, `unlinkedAt`,
`relinkRequired`, `posAuthFailures`, `posAuthLastFailureAt`, `shopLocale`, `shopWeightUnit`,
`appInstalledAt`, capability flags. (Access tokens are encrypted `SecretString` — **never** in ECL.)

**`pos_product_options`** (Shopify variant mirror): `external_id` (Shopify variant id), `product_id`
→ `pos_products`, `name`, `sku`, `upc` (← this is the Shopify GTIN/UPC source), `harmonized_system_code`,
`track_inventory`, `deleted`, `requires_shipping`, `taxable`, `mass`/`mass_unit`,
`shopify_inventory_item_external_id`, `external_updated_at`, `cost_amount`, prices via
`pos_product_option_prices`, images via `pos_product_option_images_v2`.

**`brand_product_option_matches`** (the join): `brand_link` → brand link, `faire_product_option_id` /
`faire_product_option_token` → Faire option, `pos_product_option_id` → Shopify variant (nullable),
`match_status` (UNMATCHED/MATCHED/IGNORED/DELETED_FROM_FAIRE/DELETED), `match_source`
(AUTOMATIC_BY_IMPORT / SKU / manual / …), `brand_catalog_import` (when import-created). Status is
recomputed by `DbBrandProductOptionMatch.recomputeMatchStatus()` from pos/Faire deletion state.

**`ANALYTICS.CATALOGS.PRODUCT_OPTIONS`** (Faire side): `TOKEN` (`po_…`), `PRODUCT_TOKEN` (`p_…`),
`BRAND_TOKEN` (`b_…`), `NAME`, `GLOBAL_TRADE_ITEM_NUMBER` (← Faire GTIN target; field
`globalTradeItemNumber`), `TARIFF_CODE`, `STATE`, `LIFECYCLE_STATE`. Prices in
`ANALYTICS.CATALOGS.PRODUCT_OPTION_PRICES` (`WHOLESALE_PRICE_CENTS`, `RETAIL_PRICE_CENTS`, `CURRENCY`,
`COUNTRY`, `PRICE_REGION`).

## ECL `COLUMN_NAME` cheat-sheet

`COLUMN_NAME` = Kotlin field name. The high-value ones:

- `brand_links` toggles: `pushUpc`, `pushImages`, `pushNames`, `pushDescriptions`, `pushSku`,
  `pushWeight`, `pushHarmonizedSystemCode`, `pushCountryOfOrigin`, `pushPrices`,
  `inventory_sync_enabled`, `automaticProductMatching` (not `automatic_sku_matching`), `linkState`,
  `setupStage`, `shopifySellingMethod`, `inventorySyncMode`.
- `pos_product_options`: `upc`, `sku`, `name`, `track_inventory`, `deleted`, `harmonized_system_code`.
- `brand_product_option_matches`: `match_status`, `match_source`, `pos_product_option` — the
  **association property name**, not the SQL `pos_product_option_id` column; its `NEW_VALUE`/`OLD_VALUE`
  is the linked pos option's numeric `id`.
- catalogs `product_options`: `globalTradeItemNumber`, `name`, lifecycle/state fields.

(The queries above are self-contained; for the full mechanism and more templates see the standalone
**`entity-change-log`** skill in shared-eng
([`skills/entity-change-log/SKILL.md`](https://github.com/Faire/shared-eng/blob/main/skills/entity-change-log/SKILL.md))
— if available.)

## Identifier-chain query cookbook (Snowflake current state)

```sql
-- brand + integration prefs + store, from a brand token.
-- NOTE: ANALYTICS.RETAILERS_POS columns are the SQL (snake_case) names — NOT the Kotlin field
-- names the ECL uses (e.g. SQL push_upc here vs ECL COLUMN_NAME 'pushUpc' below).
SELECT fb.TOKEN AS brand_token, bl.ID AS brand_link_id, bl.TOKEN AS brand_link_token, bl.LINK_STATE,
       bl.SETUP_STAGE, bl.PUSH_UPC, bl.PUSH_IMAGES, bl.INVENTORY_SYNC_ENABLED, bl.PUSH_PRICES,
       bl.AUTOMATIC_SKU_MATCHING, bl.SHOPIFY_SELLING_METHOD, bl.INVENTORY_SYNC_MODE,
       pl.TOKEN AS pos_link_token, pl.LINK_STATE AS pos_link_state, pl.MERCHANT_ID, pl.RELINK_REQUIRED
FROM ANALYTICS.RETAILERS_POS.FAIRE_BRANDS fb
JOIN ANALYTICS.RETAILERS_POS.BRAND_LINKS bl ON bl.FAIRE_BRAND_ID = fb.ID
JOIN ANALYTICS.RETAILERS_POS.POS_LINKS  pl ON pl.ID = bl.POS_LINK_ID
WHERE fb.TOKEN = 'b_71tesjzfzj';

-- a Faire option, its Shopify mirror, and the match row, from a product option token
SELECT m.MATCH_STATUS, m.MATCH_SOURCE, m.FAIRE_PRODUCT_OPTION_TOKEN,
       ppo.ID AS pos_option_id, ppo.SKU, ppo.UPC, ppo.DELETED AS pos_deleted,
       po.GLOBAL_TRADE_ITEM_NUMBER AS faire_gtin, po.STATE, po.LIFECYCLE_STATE
FROM ANALYTICS.RETAILERS_POS.BRAND_PRODUCT_OPTION_MATCHES m
LEFT JOIN ANALYTICS.RETAILERS_POS.POS_PRODUCT_OPTIONS ppo ON ppo.ID = m.POS_PRODUCT_OPTION_ID
LEFT JOIN ANALYTICS.CATALOGS.PRODUCT_OPTIONS po ON po.TOKEN = m.FAIRE_PRODUCT_OPTION_TOKEN
WHERE m.FAIRE_PRODUCT_OPTION_TOKEN = 'po_rpdkbpbbdm';
```

## ECL timeline cookbook (the decisive queries)

```sql
-- When was a content toggle enabled? (resolve brand_link_id first)
SELECT CHANGED_AT, OLD_VALUE, NEW_VALUE, MDC_OP
FROM ANALYTICS.KINESIS.FAIRESYNC_ENTITY_CHANGE_LOG
WHERE ENTITY_ID = 4064 AND TABLE_NAME = 'brand_links' AND COLUMN_NAME = 'pushUpc'
ORDER BY CHANGED_AT DESC LIMIT 10;

-- When did the Shopify-side source field change? (resolve pos_product_option id first)
SELECT CHANGED_AT, OLD_VALUE, NEW_VALUE, MDC_OP
FROM ANALYTICS.KINESIS.FAIRESYNC_ENTITY_CHANGE_LOG
WHERE ENTITY_ID = 317960575 AND TABLE_NAME = 'pos_product_options' AND COLUMN_NAME = 'upc'
ORDER BY CHANGED_AT DESC LIMIT 10;

-- When did the Faire-side GTIN change (catalogs side)? (resolve product_options.id first)
SELECT CHANGED_AT, OLD_VALUE, NEW_VALUE, MDC_OP
FROM ANALYTICS.KINESIS.CATALOGS_ENTITY_CHANGE_LOG
WHERE ENTITY_ID = <product_options_id> AND TABLE_NAME = 'product_options'
  AND COLUMN_NAME = 'globalTradeItemNumber'
ORDER BY CHANGED_AT DESC LIMIT 10;

-- Match status history for a variant
SELECT CHANGED_AT, COLUMN_NAME, OLD_VALUE, NEW_VALUE, MDC_OP
FROM ANALYTICS.KINESIS.FAIRESYNC_ENTITY_CHANGE_LOG
WHERE ENTITY_ID = <match_id> AND TABLE_NAME = 'brand_product_option_matches'
  -- 'pos_product_option' is the association property name (NOT the pos_product_option_id column);
  -- its NEW_VALUE/OLD_VALUE is the linked pos option's numeric id.
  AND COLUMN_NAME IN ('match_status','pos_product_option')
ORDER BY CHANGED_AT DESC;
```

**The canonical "content not synced" check (per-field):** content sync is **any-enabled** (≥1 of the
8 toggles on), so always scope this to the **specific field** that didn't sync — use that field's own
`*EnabledAt`, not an aggregate. For UPC, compare the **current** enable time
`brand_links.push_upc_enabled_at` (cleared on disable, set on enable), or equivalently the **latest**
`pushUpc`→`true` transition in the ECL (the most recent `NEW_VALUE='true'` after the last `'false'`),
against the latest `CHANGED_AT` for the source field (`pos_product_options.upc`). The same pattern
applies field-by-field: `push_names_enabled_at` vs `pos_products.name`, `push_country_of_origin_enabled_at`
vs `pos_product_options.country_of_origin` (`madeInCountry`), etc. Do **not** use `MIN(CHANGED_AT)`:
a toggle can be turned off and back on, so the _first_ enable is not the one that governs a later
change. If the source last changed _before_ that field's sync was most recently enabled and nothing
re-ran the sync, the value was never pushed — the root-cause class for "content not synced" tickets.

## Shopify Admin API cookbook (`manual-request`)

GraphQL (POST). **Read-only queries run in production** (`--env production`) — the prod guard
`ShopifyGraphQLMutationGuard` (PR #265893 / FD-256942) accepts `path=graphql.json` with query-only
bodies and rejects mutations/subscriptions (403). Use `--env new_staging` only for mutations or REST
writes:

```bash
# shop sanity check
faire api call -x POST --env production \
  -H "Accept: application/json" -H "Content-Type: text/plain; charset=utf-8" --raw \
  --data='{"query":"{ shop { name myshopifyDomain currencyCode } }"}' \
  "/shop-integration-api/shopify/admin/<pos_link_token>/manual-request?path=graphql.json"

# a variant's barcode (GTIN/UPC), sku, price, inventory — by variant gid
faire api call -x POST --env production \
  -H "Accept: application/json" -H "Content-Type: text/plain; charset=utf-8" --raw \
  --data='{"query":"{ productVariant(id:\"gid://shopify/ProductVariant/123\"){ id sku barcode price inventoryQuantity inventoryItem { id } } }"}' \
  "/shop-integration-api/shopify/admin/<pos_link_token>/manual-request?path=graphql.json"

# a product's variants + media (images)
faire api call -x POST --env production \
  -H "Accept: application/json" -H "Content-Type: text/plain; charset=utf-8" --raw \
  --data='{"query":"{ product(id:\"gid://shopify/Product/456\"){ title handle media(first:20){ nodes { ... on MediaImage { image { url } } } } variants(first:50){ nodes { id sku barcode image { url } } } } }"}' \
  "/shop-integration-api/shopify/admin/<pos_link_token>/manual-request?path=graphql.json"
```

GET / REST (allowed in prod; `path` is a REST resource path, including nested resources
such as `custom_collections/{id}.json` or `products/{id}.json`). Put the Faire URL **before**
`--query path=...` — yargs' positional is also named `path`, so `--query path=` first is eaten:

```bash
faire api call "/shop-integration-api/shopify/admin/<pos_link_token>/manual-request" \
  -x GET --env production --raw \
  -H "Accept: application/json" \
  --query path=custom_collections/123.json
```

Notes: `<pos_link_token>` is the `pos_links.token` (`rpos_…`); resolve it via the identifier-chain
query. `path=graphql.json` → GraphQL; any other `path` → REST. Nested REST paths and query strings
(`orders.json?status=any`) are resolved with OkHttp `HttpUrl` against `{shop}.myshopify.com`.
`override_api_version=YYYY-MM` is
available. In production, POST is restricted to `path=graphql.json` with query-only bodies
(mutations/subscriptions and REST POST writes are 403; switch to `--env new_staging` for those);
REST GET reads are unrestricted in prod. GraphQL schema reference:
<https://shopify.dev/docs/api/admin-graphql/latest>. Internal how-to:
<https://www.notion.so/faire/17e2efb5c25a8042bd9dfa6c82d02e4d>.
