package com.faire.layout.migrating

import com.faire.localization.StringsBundleProvider

/**
 * Registers the layout-migrating strings bundle, backed by
 * `src/main/resources/layout_migrating/strings_<locale>.properties`.
 *
 * The `layout_migrating/` subdirectory keeps each locale file at a unique classpath path so it
 * survives `singlejar`'s first-wins deduplication when the fat `_deploy.jar` is built.
 */
class LayoutMigratingStringsBundleProvider : StringsBundleProvider {
    override fun bundleResourcePath(): String = "layout_migrating/strings"
}
