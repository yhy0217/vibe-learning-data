# Examples: Code Pointers

Load this file when writing or reviewing code pointers, especially for FE tasks.

---

## Role tags

| Tag     | Meaning                     | Agent action                           |
| ------- | --------------------------- | -------------------------------------- |
| CREATE  | New file/class/component    | Write from scratch                     |
| MODIFY  | Existing file needs changes | Read first, then edit                  |
| CALL    | External RPC/API to invoke  | Import and call, don't implement       |
| QUERY   | Database table to read from | Write query, reference schema          |
| PATTERN | Existing code to follow     | Read for style/structure, don't modify |
| TEST    | Test file to create/update  | Write tests for this task's code       |

---

## Good/Bad: generic vs. grounded

**Bad (generic, not grounded in EDD):**

```text
Code pointers:
- Create service file
- Add tests
```

**Good (role-tagged, EDD-grounded):**

```text
- `CREATE` — `catalogs/src/main/kotlin/com/faire/catalogs/false_oos/FalseOosDetectionService.kt`
- `MODIFY` — `packages/brand-portal/src/views/products/ProductsPageLayout.tsx` — add banner slot
- `CALL` — `GetBrandInventorySyncEnabled() WebAction (shop-integration service)`
- `QUERY` — `catalog_product_options table` — filter is_purchasable = false
- `PATTERN` — `catalogs/.../InventoryService.kt` — follow for service structure
- `TEST` — `catalogs/src/test/kotlin/com/faire/catalogs/false_oos/FalseOosDetectionServiceTest.kt`
```

---

## FE PATTERN pointer quality

Every FE PATTERN pointer must name a specific file from the EDD, not a generic folder.

**Bad (generic folder — not actionable):**

```text
- `PATTERN` — `packages/brand-portal/src/components/` — follow existing modal patterns
```

**Good (EDD-grounded specific file):**

```text
- `PATTERN` — `packages/brand-portal/src/components/promotions/PromotionCollectionTable.tsx` — follow column definition + pagination structure
- `PATTERN` — `packages/brand-portal/src/components/oos-to-preorder/hooks/useMarkAvailable.ts` — follow optimistic-update pattern for write mutation
```

---

## Inline code for common pointer types

**SQL (Flyway `.sqm` format):**

```sql
CREATE TABLE `false_oos_product_option_exclusion` (
  `id` BIGINT NOT NULL,
  `version` BIGINT NOT NULL DEFAULT 0,
  `created_at` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `brand_token` VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  `product_option_token` VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_false_oos_excl_brand` (`brand_token`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

**API response shape:**

```json
{
  "shouldShowBanner": true,
  "falseOosCount": 12
}
```

**Feature toggle setting (Faire Settings framework):**

```kotlin
@FeatureToggleSetting(
  name = "FALSE_OOS_BANNER_ENABLED",
  description = "Enables the false OOS banner for brands",
  defaultValue = false
)
class FalseOosBannerEnabledSetting
```

---

## Inferring pointers from EDD

1. Read the EDD section named in `Implements`
2. Extract file paths, class names, table names mentioned
3. Apply role tags: new file → CREATE, existing file → MODIFY
4. Mirror test path: `src/main/kotlin/...Foo.kt` → `src/test/kotlin/...FooTest.kt`
5. Find PATTERN by searching EDD for "similar to", "follows", or "existing" language

If EDD lacks detail: flag as upstream EDD quality issue. Do NOT make up paths.
