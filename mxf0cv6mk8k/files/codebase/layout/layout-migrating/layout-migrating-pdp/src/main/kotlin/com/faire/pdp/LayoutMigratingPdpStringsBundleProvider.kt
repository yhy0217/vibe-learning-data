package com.faire.pdp

import com.faire.localization.StringsBundleProvider

/**
 * Registers the PDP strings bundle, backed by
 * `src/main/resources/layout_migrating_pdp/strings_<locale>.properties`.
 *
 * The bundle lives here rather than in `backend-product-details-page` so that both the monolith and
 * the standalone Layout service resolve the same keys: bundle discovery is a `ServiceLoader` scan of
 * the runtime classpath, and Layout's `_deploy.jar` does not contain monolith module resources.
 *
 * The `layout_migrating_pdp/` subdirectory keeps each locale file at a unique classpath path so it
 * survives `singlejar`'s first-wins deduplication when a fat `_deploy.jar` is built.
 */
class LayoutMigratingPdpStringsBundleProvider : StringsBundleProvider {
    override fun bundleResourcePath(): String = "layout_migrating_pdp/strings"
}
