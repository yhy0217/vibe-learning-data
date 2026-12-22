package com.faire.shipments

import com.faire.localization.StringsBundleProvider

/**
 * Registers the shipping-migrating strings bundle, backed by
 * `src/main/resources/shipping_migrating/strings_<locale>.properties`.
 *
 * The `shipping_migrating/` subdirectory keeps each locale file at a unique classpath path so it
 * survives `singlejar`'s first-wins deduplication when any service that depends on
 * shipping-migrating (including the monolith) packages its fat `_deploy.jar`.
 */
class ShippingMigratingStringsBundleProvider : StringsBundleProvider {
    override fun bundleResourcePath(): String = "shipping_migrating/strings"
}
