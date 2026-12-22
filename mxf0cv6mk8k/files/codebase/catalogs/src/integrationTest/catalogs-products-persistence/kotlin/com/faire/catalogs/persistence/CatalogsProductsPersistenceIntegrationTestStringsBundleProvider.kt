package com.faire.catalogs.persistence

import com.faire.localization.StringsBundleProvider

/**
 * Registers a strings bundle scoped to catalogs-products-persistence's integrationTest, backed by
 * `src/integrationTest/resources/catalogs_products_persistence_integration_test_strings/strings_<locale>.properties`.
 */
class CatalogsProductsPersistenceIntegrationTestStringsBundleProvider : StringsBundleProvider {
    override fun bundleResourcePath(): String = "catalogs_products_persistence_integration_test_strings/strings"
}
