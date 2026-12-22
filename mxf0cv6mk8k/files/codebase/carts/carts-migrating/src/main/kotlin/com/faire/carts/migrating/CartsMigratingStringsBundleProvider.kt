package com.faire.carts.migrating

import com.faire.localization.StringsBundleProvider

/**
 * Registers the carts-migrating strings bundle, backed by
 * `src/main/resources/carts_migrating/strings_<locale>.properties`.
 *
 * The `carts_migrating/` subdirectory keeps each locale file at a unique classpath path so it
 * survives `singlejar`'s first-wins deduplication when the fat `_deploy.jar` is built.
 *
 * The bundle sits on both the monolith and the carts-service classpath, so a key must live here
 * or in the owning module's bundle, never in both — duplicate keys fail translation CI.
 */
class CartsMigratingStringsBundleProvider : StringsBundleProvider {
    override fun bundleResourcePath(): String = "carts_migrating/strings"
}
