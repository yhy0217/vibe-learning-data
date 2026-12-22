package com.faire.catalogs.bulk_products

import com.faire.localization.StringsBundleProvider

/**
 * Registers the bulk uploader strings bundle, backed by
 * `src/main/resources/catalogs_brand_bulk_products_migrating/strings_<locale>.properties`.
 *
 * The `catalogs_brand_bulk_products_migrating/` subdirectory keeps each locale file at a unique classpath path so it survives
 * `singlejar`'s first-wins deduplication when the fat `_deploy.jar` is built.
 */
class CatalogsBrandBulkProductsStringsBundleProvider : StringsBundleProvider {
    override fun bundleResourcePath(): String = "catalogs_brand_bulk_products_migrating/strings"
}
