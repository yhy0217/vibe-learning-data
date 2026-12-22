package com.faire.carts

import com.faire.localization.StringsBundleProvider

/**
 * Registers the carts-service strings bundle, backed by
 * `src/main/resources/carts/strings_<locale>.properties`.
 *
 * The `carts/` subdirectory keeps each locale file at a unique classpath path, so they survive
 * `singlejar`'s first-wins deduplication when the fat `_deploy.jar` is built.
 */
class CartsStringsBundleProvider : StringsBundleProvider {
    override fun bundleResourcePath(): String = "carts/strings"
}
