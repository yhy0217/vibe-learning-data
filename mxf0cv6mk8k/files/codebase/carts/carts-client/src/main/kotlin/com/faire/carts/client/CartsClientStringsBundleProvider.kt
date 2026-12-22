package com.faire.carts.client

import com.faire.localization.StringsBundleProvider

/**
 * Registers the carts-client strings bundle, backed by
 * `src/main/resources/carts_client/strings_<locale>.properties`.
 *
 * The `carts_client/` subdirectory keeps each locale file at a unique classpath path so it
 * survives `singlejar`'s first-wins deduplication when the monolith fat `_deploy.jar` is built.
 */
class CartsClientStringsBundleProvider : StringsBundleProvider {
    override fun bundleResourcePath(): String = "carts_client/strings"
}
