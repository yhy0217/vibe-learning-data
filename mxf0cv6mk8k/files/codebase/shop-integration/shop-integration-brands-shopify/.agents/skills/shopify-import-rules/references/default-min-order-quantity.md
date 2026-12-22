# Default minimum order quantity

A brand link and a catalog import each carry a default minimum order quantity (MOQ) beside their default case
size. It is a whole number of **units**, like an MOQ import rule, and only product create reads it.

## Data

- `brand_links.default_min_order_quantity` (`DbBrandLink.defaultMinOrderQuantity`): not null, default 1. Returned in
  `RetailerPosBrandLinkSettings.defaultMinOrderQuantity` for every brand, whatever the toggle.
- `brand_catalog_imports.default_min_order_quantity` (`DbBrandCatalogImport.default_min_order_quantity`): nullable.
  The import modal may send `BrandCatalogImport.defaultMinOrderQuantity`; null means "use the link's".
- Both accept 1 to `ImportQuantityLimits.MAX_UNITS` (1,000,000), the same cap as an import rule's case pack size.
  `UpdateBrandSettingsAction` and `ValidatedCatalogImportRequest` reject anything else with a 400.

## Product create

`ShopifyToFaireProductConverter.toFaireCreateInternalProduct` takes `minOrderQuantity` next to `caseSize`:

- Catalog import: the import's MOQ, else the link's.
- New-product job (auto-create and orphan resurrection) and the admin diagnostics dry run: the link's.

With `ENABLE_BRAND_SHOPIFY_DEFAULT_MOQ_261116` on for the brand, the MOQ is the resolved MOQ import rule (only
when the rules toggle is on and a rule produced a value), else the passed MOQ. It is rounded up to a whole case of
the effective case size. With the toggle off, the passed MOQ is ignored and the request is exactly what it was
before the field existed.

Matched products, new variants on existing Faire products and existing Faire products never read it.

## Settings writes

`BrandLinkSettingsCRUDService` writes the link's default MOQ on every settings save:

- Toggle off: the MOQ is set to the (new or stored) default case size, whatever the request sends, capped at
  `ImportQuantityLimits.MAX_UNITS` so the app's next save passes validation. Rounding at create brings it back up
  to a whole case.
- Toggle on: case size and MOQ are saved independently. A case size change leaves the MOQ alone, and a sent MOQ
  that differs from the stored one must be a multiple of the resulting case size, or the save fails with a 400 and
  nothing is written. Resending the stored MOQ (the app sends the whole settings object) is never rejected.

## Backfill

`DefaultMinOrderQuantityBackfill` (Backfila, optional comma-separated `brandTokens` to limit it to those brands) sets
every brand link's default MOQ to its default case size. It skips brands with the toggle on, so it never overwrites
a value the brand chose, and links that already match. A dry run writes nothing. It counts links by outcome in
`DefaultMinOrderQuantityBackfillMetric`. Run it after the column ships and before any brand gets the toggle in
production.

## How to test

- Precedence and rounding: `ShopifyToFaireProductConverterTest` with `convertProduct(minOrderQuantity = ...)`.
- Import vs link default: `BrandCatalogImportServiceTest`. End to end on auto-create:
  `CreateFaireBrandProductJobHandlerComponentTest`.
- Settings writes: `UpdateBrandSettingsActionTest`. Import request validation:
  `ValidatedCatalogImportRequestTest`.
- Backfill: `DefaultMinOrderQuantityBackfillTest`.
- The toggle's test default is `true`; turn it off with
  `settingsMutator.writeSingleValue(ENABLE_BRAND_SHOPIFY_DEFAULT_MOQ_261116, false)`.
