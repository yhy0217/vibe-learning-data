package com.faire.catalogs

import com.faire.localization.StringsBundleProvider

/**
 * Registers the catalogs-service strings bundle, backed by
 * `src/main/resources/catalogs/strings_<locale>.properties`.
 *
 * The `catalogs/` subdirectory keeps each locale file at a unique classpath path so it survives
 * `singlejar`'s first-wins deduplication when the fat `_deploy.jar` is built.
 */
class CatalogsStringsBundleProvider : StringsBundleProvider {
    override fun bundleResourcePath(): String = "catalogs/strings"
}
