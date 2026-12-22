package com.faire.catalogs.client

import com.faire.localization.StringsBundleProvider

/**
 * Registers the catalogs-client strings bundle, backed by
 * `src/main/resources/catalogs_client/strings_<locale>.properties`.
 *
 * The `catalogs_client/` subdirectory keeps each locale file at a unique classpath path so it
 * survives `singlejar`'s first-wins deduplication when any service that depends on catalogs-client
 * packages its fat `_deploy.jar`.
 */
class CatalogsClientStringsBundleProvider : StringsBundleProvider {
    override fun bundleResourcePath(): String = "catalogs_client/strings"
}
