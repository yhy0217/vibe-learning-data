# Area A — Product & variant import + matching

Companion playbook to [../SKILL.md](../SKILL.md); see [../reference.md](../reference.md) for the
full table/column catalog, entity↔table↔file mapping, and query cookbooks. All paths are relative to
repo root.

What governs it: `automaticProductMatching` (col `automatic_sku_matching`) and the catalog import
flow. Key tables: `pos_products`, `pos_product_options`, `brand_product_option_matches`,
`brand_catalog_imports`, `faire_brand_products`, `faire_brand_product_options`. Key code:
`faire/brand/catalog/BrandCatalogImport{Job,Service,StateMachine}`,
`faire/brand/catalog/sync/CreateFaireBrandProductJob(Handler)`, `FaireProductCreationHelper`,
`faire/brand/product_match/` (matching + `DbBrandProductOptionMatch.recomputeMatchStatus`).

Common root causes / hypotheses:

- **Two distinct Shopify products merged into one Faire product** (or one product split): import/matching grouped them —
  inspect how products/variants are keyed during creation/matching (shared SKU/handle/title?), and
  the `match_source` + `brandCatalogImport` on the resulting match rows.
- Variant not importing: option deleted on Shopify (`pos_product_options.deleted`), excluded by an
  import preference (`DbPosProductImportPreference` / `MarkUnmatchedPosProductsAsDoNotImportJob`), or
  the brand link not `LINKED` / `setupStage` not `COMPLETED`.
- Variant matched to the wrong Faire option: check `brand_product_option_matches.match_source` and
  whether a stale match exists; `recomputeMatchStatus` keeps a match row even after a pos option is
  deleted.
- Shopify Product not imported to Faire: check if the Shopify product has been matched to an existing product with existing SKUs.
