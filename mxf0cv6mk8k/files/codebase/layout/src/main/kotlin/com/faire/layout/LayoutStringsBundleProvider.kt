package com.faire.layout

import com.faire.localization.StringsBundleProvider

/**
 * Registers the layout-service strings bundle, backed by
 * `src/main/resources/layout/strings_<locale>.properties`.
 *
 * The `layout/` subdirectory keeps each locale file at a unique classpath path, so they survive
 * `singlejar`'s first-wins deduplication when the fat `_deploy.jar` is built.
 */
class LayoutStringsBundleProvider : StringsBundleProvider {
    override fun bundleResourcePath(): String = "layout/strings"
}
