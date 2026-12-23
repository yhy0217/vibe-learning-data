# Area D — Content sync (GTIN/UPC, images, title, description, weight, HS code, country of origin)

Companion playbook to [../SKILL.md](../SKILL.md); see [../reference.md](../reference.md) for the
full table/column catalog, entity↔table↔file mapping, and query cookbooks. All paths are relative to
repo root.

What governs it: 8 per-field toggles on `brand_links` — `pushNames`, `pushDescriptions`,
`pushImages`, `pushSku`, `pushUpc`, `pushHarmonizedSystemCode`, `pushWeight`, `pushCountryOfOrigin`
(each with a `*EnabledAt` sibling timestamp). **Content sync is enabled iff ≥1 of the 8 fields is on
(any-enabled), _not_ the legacy all-or-nothing `pushNames && pushDescriptions && pushImages`.** So
`contentSyncEnabled` = `pushNames || pushDescriptions || pushImages || pushSku || pushUpc ||
pushHarmonizedSystemCode || pushWeight || pushCountryOfOrigin` (any field on); `fullContentSyncEnabled`
is the separate getter that requires **all 8** on. `enableContentSync()` turns the whole set on at
once, but each toggle is independent — a brand can have, e.g., only `pushUpc` on, and content sync is
still "enabled". Always triage at the **per-field** level: read the individual toggle and its
`*EnabledAt`, never assume the whole set moves together.

**8-field → Faire attribute mapping** (toggle → `ContentSyncField` → Faire update-mask path →
Shopify-mirror source; from `faire/brand/sync/content_sync/ContentSyncField.kt`):

| `brand_links` toggle (+ `*EnabledAt`) | `ContentSyncField`       | Faire attribute (mask path)      | Shopify mirror source                                    |
| ------------------------------------- | ------------------------ | -------------------------------- | -------------------------------------------------------- |
| `pushNames`                           | `NAME`                   | `name`                           | `pos_products.name`                                      |
| `pushDescriptions`                    | `DESCRIPTION`            | `description`                    | `pos_products.description`                               |
| `pushImages`                          | `IMAGES`                 | `images`                         | `pos_products.imagesV2` / `pos_product_options.imagesV2` |
| `pushSku`                             | `SKU`                    | `brandCode`                      | `pos_product_options.sku`                                |
| `pushUpc`                             | `UPC`                    | `gtin` (`globalTradeItemNumber`) | `pos_product_options.upc`                                |
| `pushHarmonizedSystemCode`            | `HARMONIZED_SYSTEM_CODE` | `tariffCode`                     | `pos_product_options.harmonized_system_code`             |
| `pushWeight`                          | `WEIGHT`                 | `measurements`                   | `pos_product_options.mass` / `mass_unit`                 |
| `pushCountryOfOrigin`                 | `COUNTRY_OF_ORIGIN`      | `madeInCountry`                  | `pos_product_options.countryOfOrigin`                    |

The Faire GTIN target lands in `ANALYTICS.CATALOGS.PRODUCT_OPTIONS.GLOBAL_TRADE_ITEM_NUMBER`; images
push via `faire/brand/catalog/FaireProductImagePusher`. Non-image content flows through
`faire/brand/sync/content_sync/` (`BrandProductContentSyncService`, gated by
`NonImageContentSyncValidator`); only the fields whose toggle is on are pushed. **Country of origin
has an extra gate:** besides `pushCountryOfOrigin` it also requires the per-brand feature toggle
`ENABLE_SHOPIFY_COUNTRY_OF_ORIGIN_CONTENT_UPDATE_SYNC_251127`.

Common root causes / hypotheses:

- **GTIN/UPC not on Faire**: (1) `brand_links.pushUpc` enabled _after_ the Shopify `upc`
  was last set — value never re-synced (verify both timelines in the ECL: `brand_links.pushUpc`
  enabled-at vs `pos_product_options.upc` changed-at). (2) GTIN rejected by Faire validation —
  see catalogs `ProductOptionGTINValidator` (`GlobalTradeItemNumber` must be a valid UPC/EAN). (3)
  UPC present on Shopify product but on a different variant than the matched one.
- **Images not syncing per variant**: Shopify variant has no image assigned (product-level
  only), or multiple colorways map to one variant; check `pos_product_options.imagesV2` mirror vs
  Shopify media, and `pushImages`. `getPrimaryImageUrl()` falls back to the product image when the
  option has none.
- Title/description not updated: `pushNames`/`pushDescriptions` off or enabled after the change.
- **"Is content sync enabled?"** — enabled iff **≥1** of the 8 toggles is on (any-enabled). Don't
  conclude "off" just because the legacy `pushNames && pushDescriptions && pushImages` trio isn't all
  on; one field (e.g. `pushUpc`) being on is enough. Triage **per field**: for the specific attribute
  that didn't sync, check that field's toggle and its `*EnabledAt` (e.g. `pushCountryOfOrigin` +
  `pushCountryOfOriginEnabledAt` for `madeInCountry`), compared against the source field's last
  change — see the per-field `*EnabledAt` timing check in [../reference.md](../reference.md).
