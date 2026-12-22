package com.faire.product

import com.faire.localization.StringsBundleProvider

/**
 * Registers a strings bundle scoped to backend-products-persistence's integrationTest, backed by
 * `src/integrationTest/resources/backend_products_persistence_integration_test_strings/strings_<locale>.properties`.
 */
class BackendProductsPersistenceIntegrationTestStringsBundleProvider : StringsBundleProvider {
    override fun bundleResourcePath(): String = "backend_products_persistence_integration_test_strings/strings"
}
