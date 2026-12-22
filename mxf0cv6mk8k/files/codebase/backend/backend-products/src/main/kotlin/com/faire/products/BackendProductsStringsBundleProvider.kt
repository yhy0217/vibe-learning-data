// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products

import com.faire.localization.StringsBundleProvider

/**
 * Registers the backend-products strings bundle, backed by
 * `src/main/resources/backend_products/strings_<locale>.properties`.
 *
 * The `backend_products/` subdirectory keeps each locale file at a unique classpath path so it
 * survives `singlejar`'s first-wins deduplication when the monolith fat `_deploy.jar` is built.
 */
class BackendProductsStringsBundleProvider : StringsBundleProvider {
    override fun bundleResourcePath(): String = "backend_products/strings"
}
